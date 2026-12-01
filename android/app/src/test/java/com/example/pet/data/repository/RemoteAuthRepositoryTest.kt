package com.example.pet.data.repository

import com.example.pet.data.UserRole
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

private class InMemoryAuthStorage(
    override var sessionId: String? = null,
    override var email: String? = null,
    override var role: UserRole? = null,
    override var fullName: String? = null,
    override var phone: String? = null,
    override var pendingRegisterEmail: String? = null,
    override var pendingRegisterRole: UserRole? = null,
    override var pendingResetEmail: String? = null,
    override var pendingResetToken: String? = null
) : AuthStorage {
    override fun clearSession() {
        sessionId = null
        email = null
        role = null
        fullName = null
        phone = null
    }
}

private class RecordedRequest(
    val method: String,
    val path: String,
    val sessionHeader: String?,
    val body: String
)

class RemoteAuthRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val requests = mutableListOf<RecordedRequest>()
    private var handler: (RecordedRequest, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        requests.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val recorded = RecordedRequest(
                method = ex.requestMethod,
                path = ex.requestURI.path,
                sessionHeader = ex.requestHeaders.getFirst("X-Session-Id"),
                body = body
            )
            requests.add(recorded)
            handler(recorded, ex)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun respond(ex: HttpExchange, code: Int, body: String = "", sessionId: String? = null) {
        if (sessionId != null) {
            ex.responseHeaders.add("X-Session-Id", sessionId)
        }
        if (body.isNotEmpty()) {
            ex.responseHeaders.add("Content-Type", "application/json")
        }
        val bytes = body.toByteArray()
        if (bytes.isEmpty()) {
            ex.sendResponseHeaders(code, -1)
        } else {
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        ex.close()
    }

    @Test
    fun registerResendAndConfirmPersistsSessionAcrossRecreation() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "stale-session")
        val synced = mutableListOf<AuthUser?>()
        handler = { req, ex ->
            when (req.path) {
                "/users/register" -> {
                    val json = JSONObject(req.body)
                    assertEquals("Иванов Иван", json.getString("fullName"))
                    assertEquals("ivan@example.com", json.getString("email"))
                    assertEquals("OWNER", json.getString("role"))
                    assertNull(req.sessionHeader)
                    respond(ex, 202)
                }
                "/users/register/resend" -> {
                    assertEquals("ivan@example.com", JSONObject(req.body).getString("email"))
                    assertNull(req.sessionHeader)
                    respond(ex, 202)
                }
                "/users/register/confirm" -> {
                    val json = JSONObject(req.body)
                    assertEquals("ivan@example.com", json.getString("email"))
                    assertEquals("123456", json.getString("code"))
                    assertNull(req.sessionHeader)
                    respond(ex, 201, sessionId = "new-sess-1")
                }
                "/users/me" -> {
                    assertEquals("new-sess-1", req.sessionHeader)
                    respond(
                        ex,
                        200,
                        """{"fullName":"Иванов Иван","email":"ivan@example.com","phone":"9161234567","role":"OWNER"}"""
                    )
                }
                else -> respond(ex, 404)
            }
        }

        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl, onUserChanged = { synced.add(it) })
        assertTrue(repo.register("Иванов Иван", "9161234567", " Ivan@Example.com ", "secret123", UserRole.Owner).isSuccess)
        assertTrue(repo.resendCode().isSuccess)

        val recreated = RemoteAuthRepository(storage, baseUrl = baseUrl, onUserChanged = { synced.add(it) })
        val confirmed = recreated.confirmCode("123456")
        assertTrue(confirmed.isSuccess)
        assertEquals(UserRole.Owner, confirmed.getOrThrow())
        assertEquals("new-sess-1", storage.sessionId)
        assertEquals("ivan@example.com", recreated.account.value?.email)
        assertEquals("Иванов Иван", synced.last()?.fullName)
    }

    @Test
    fun registerReturnsServerValidationMessageAndConflict() = runBlocking {
        val storage = InMemoryAuthStorage()
        var nextCode = 400
        handler = { _, ex ->
            if (nextCode == 400) {
                respond(ex, 400, """{"errors":["Некорректный номер телефона"]}""")
            } else {
                respond(ex, 409, """{"errors":["Пользователь с таким e-mail уже существует"]}""")
            }
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl)
        val bad = repo.register("Иванов Иван", "123", "a@b.ru", "12345678", UserRole.Owner)
        assertEquals("Некорректный номер телефона", bad.exceptionOrNull()?.message)

        nextCode = 409
        val conflict = repo.register("Иванов Иван", "9161234567", "a@b.ru", "12345678", UserRole.Owner)
        assertTrue(conflict.exceptionOrNull() is AccountExistsException)
    }

    @Test
    fun login401ThrowsInvalidCredentialsAnd200SyncsProfile() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "old-session")
        val synced = mutableListOf<AuthUser?>()
        handler = { req, ex ->
            when (req.path) {
                "/users/login" -> {
                    assertNull(req.sessionHeader)
                    val json = JSONObject(req.body)
                    if (json.getString("password") == "wrong") {
                        respond(ex, 401, """{"errors":["Неверный e-mail или пароль"]}""")
                    } else {
                        respond(ex, 200, sessionId = "sess-login")
                    }
                }
                "/users/me" -> {
                    assertEquals("sess-login", req.sessionHeader)
                    respond(
                        ex,
                        200,
                        """{"fullName":"Петров Пётр","email":"p@example.com","phone":"9991112233","role":"VOLUNTEER"}"""
                    )
                }
                else -> respond(ex, 404)
            }
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl, onUserChanged = { synced.add(it) })
        val failed = repo.login("p@example.com", "wrong")
        assertTrue(failed.exceptionOrNull() is InvalidCredentialsException)

        val ok = repo.login(" P@Example.com ", "good1234")
        assertEquals(UserRole.Volunteer, ok.getOrThrow())
        assertEquals(UserRole.Volunteer, repo.account.value?.role)
        assertEquals("Петров Пётр", synced.last()?.fullName)
    }

    @Test
    fun verifySessionHandlesValidInvalidAndOffline() = runBlocking {
        val validStorage = InMemoryAuthStorage(sessionId = "s1", email = "a@b.ru", role = UserRole.Owner)
        val synced = mutableListOf<AuthUser?>()
        handler = { _, ex ->
            respond(ex, 200, """{"fullName":"Сидоров Сидор","email":"a@b.ru","phone":"9001112233","role":"OWNER"}""")
        }
        val repo1 = RemoteAuthRepository(validStorage, baseUrl = baseUrl, onUserChanged = { synced.add(it) })
        val valid = repo1.verifySession()
        assertTrue(valid is SessionCheckResult.Valid)
        assertEquals("Сидоров Сидор", synced.last()?.fullName)

        handler = { _, ex -> respond(ex, 401, """{"errors":["Требуется авторизация"]}""") }
        val invalid = repo1.verifySession()
        assertTrue(invalid is SessionCheckResult.Invalid)
        assertNull(validStorage.sessionId)
        assertNull(repo1.account.value)
        assertNull(synced.last())

        val offlineStorage = InMemoryAuthStorage(sessionId = "s2", email = "a@b.ru", role = UserRole.Owner)
        val deadRepo = RemoteAuthRepository(offlineStorage, baseUrl = "http://127.0.0.1:1")
        val offline = deadRepo.verifySession()
        assertTrue(offline is SessionCheckResult.Offline)
        assertNotNull(deadRepo.account.value)
    }

    @Test
    fun passwordResetFlowCompletesAcrossSteps() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "existing")
        handler = { req, ex ->
            assertNull(req.sessionHeader)
            when (req.path) {
                "/users/password/reset/request" -> {
                    assertEquals("user@example.com", JSONObject(req.body).getString("email"))
                    respond(ex, 202)
                }
                "/users/password/reset/confirm" -> {
                    val json = JSONObject(req.body)
                    assertEquals("user@example.com", json.getString("email"))
                    assertEquals("654321", json.getString("code"))
                    respond(ex, 200, """{"resetToken":"tok-999"}""")
                }
                "/users/password/reset" -> {
                    val json = JSONObject(req.body)
                    assertEquals("tok-999", json.getString("resetToken"))
                    assertEquals("newpass123", json.getString("newPassword"))
                    respond(ex, 204)
                }
                else -> respond(ex, 404)
            }
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl)
        assertTrue(repo.requestPasswordReset(" User@Example.com ").isSuccess)
        assertTrue(repo.resendResetCode().isSuccess)
        assertTrue(repo.confirmResetCode("654321").isSuccess)
        assertTrue(repo.resetPassword("newpass123").isSuccess)
        assertNull(storage.pendingResetToken)
        assertNull(storage.pendingResetEmail)
    }

    @Test
    fun authenticatedEmailProfilePasswordChangeAndLogout() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "sess-auth", email = "old@example.com", role = UserRole.Owner)
        val synced = mutableListOf<AuthUser?>()
        handler = { req, ex ->
            assertEquals("sess-auth", req.sessionHeader)
            when (req.path) {
                "/users/email" -> {
                    val newEmail = JSONObject(req.body).getString("email")
                    if (newEmail == "taken@example.com") {
                        respond(ex, 409, """{"errors":["Этот e-mail уже занят другим аккаунтом"]}""")
                    } else {
                        respond(
                            ex,
                            200,
                            """{"fullName":"Иван Петров","email":"$newEmail","phone":"9160001122","role":"OWNER"}"""
                        )
                    }
                }
                "/users/me" -> {
                    assertEquals("PATCH", req.method)
                    val json = JSONObject(req.body)
                    respond(
                        ex,
                        200,
                        """{"fullName":"${json.getString("fullName")}","email":"new@example.com","phone":"${json.getString("phone")}","role":"OWNER"}"""
                    )
                }
                "/users/password/change" -> {
                    val json = JSONObject(req.body)
                    if (json.getString("currentPassword") == "bad") {
                        respond(ex, 403, """{"errors":["Неверный текущий пароль"]}""")
                    } else {
                        respond(ex, 204)
                    }
                }
                "/users/logout" -> respond(ex, 204)
                else -> respond(ex, 404)
            }
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl, onUserChanged = { synced.add(it) })
        assertTrue(repo.changeEmail("taken@example.com").exceptionOrNull() is AccountExistsException)
        assertTrue(repo.changeEmail("New@Example.com").isSuccess)
        assertEquals("new@example.com", repo.account.value?.email)

        assertTrue(repo.updateProfile("Иван Петров", "9160001122").isSuccess)
        assertEquals("Иван Петров", synced.last()?.fullName)

        assertTrue(repo.changePassword("bad", "next12345").exceptionOrNull() is WrongPasswordException)
        assertTrue(repo.changePassword("old12345", "next12345").isSuccess)

        repo.logout()
        assertEquals("/users/logout", requests.last().path)
        assertEquals("sess-auth", requests.last().sessionHeader)
        assertNull(storage.sessionId)
        assertNull(repo.account.value)
        assertNull(synced.last())
    }

    @Test
    fun logoutOfflineStillClearsLocalAnd401InvalidatesSession() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "s-offline", email = "a@b.ru", role = UserRole.Owner)
        val offlineRepo = RemoteAuthRepository(storage, baseUrl = "http://127.0.0.1:1")
        offlineRepo.logout()
        assertNull(storage.sessionId)
        assertNull(offlineRepo.account.value)

        val noSessionRepo = RemoteAuthRepository(InMemoryAuthStorage(), baseUrl = baseUrl)
        assertTrue(noSessionRepo.verifySession() is SessionCheckResult.Invalid)

        val expiredStorage = InMemoryAuthStorage(sessionId = "expired", email = "a@b.ru", role = UserRole.Owner)
        handler = { _, ex -> respond(ex, 401, """{"errors":["Требуется авторизация"]}""") }
        val expiredRepo = RemoteAuthRepository(expiredStorage, baseUrl = baseUrl)
        assertTrue(expiredRepo.changePassword("old12345", "new12345").isFailure)
        assertNull(expiredStorage.sessionId)
        assertNull(expiredRepo.account.value)
    }

    @Test
    fun wrongResetCodeKeepsPendingEmailForRetry() = runBlocking {
        val storage = InMemoryAuthStorage()
        var attempt = 0
        handler = { req, ex ->
            when (req.path) {
                "/users/password/reset/request" -> respond(ex, 202)
                "/users/password/reset/confirm" -> {
                    attempt++
                    if (attempt == 1) {
                        respond(ex, 400, """{"errors":["Неверный код"]}""")
                    } else {
                        respond(ex, 200, """{"resetToken":"tok-retry"}""")
                    }
                }
                else -> respond(ex, 404)
            }
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl)
        assertTrue(repo.requestPasswordReset("retry@example.com").isSuccess)
        val fail = repo.confirmResetCode("000000")
        assertEquals("Неверный код", fail.exceptionOrNull()?.message)
        assertEquals("retry@example.com", storage.pendingResetEmail)
        assertTrue(repo.confirmResetCode("123456").isSuccess)
        assertEquals("tok-retry", storage.pendingResetToken)
    }

    @Test
    fun verifySessionHandlesMalformed200WithoutCrash() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "s1", email = "a@b.ru", role = UserRole.Owner)
        handler = { _, ex -> respond(ex, 200, "<html>captive portal</html>") }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl)
        val result = repo.verifySession()
        assertTrue(result is SessionCheckResult.Offline)
        assertNotNull(repo.account.value)
    }

    @Test
    fun confirmCodeRecoversIfBodyEmptyAndFetchMeFails() = runBlocking {
        val storage = InMemoryAuthStorage()
        handler = { req, ex ->
            when (req.path) {
                "/users/register" -> respond(ex, 202)
                "/users/register/confirm" -> respond(ex, 201, sessionId = "sess-201")
                "/users/me" -> respond(ex, 500, """{"errors":["fail"]}""")
                else -> respond(ex, 404)
            }
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl)
        assertTrue(repo.register("Иванов Иван", "9161234567", "rec@example.com", "secret123", UserRole.Volunteer).isSuccess)
        val confirmed = repo.confirmCode("123456")
        assertTrue(confirmed.isSuccess)
        assertEquals(UserRole.Volunteer, confirmed.getOrThrow())
        assertEquals("sess-201", storage.sessionId)
        assertNull(storage.pendingRegisterEmail)
    }

    @Test
    fun passwordResetSurvivesRecreationBetweenEveryStep() = runBlocking {
        val storage = InMemoryAuthStorage()
        handler = { req, ex ->
            when (req.path) {
                "/users/password/reset/request" -> respond(ex, 202)
                "/users/password/reset/confirm" -> respond(ex, 200, """{"resetToken":"tok-persist"}""")
                "/users/password/reset" -> respond(ex, 204)
                else -> respond(ex, 404)
            }
        }
        val repo1 = RemoteAuthRepository(storage, baseUrl = baseUrl)
        assertTrue(repo1.requestPasswordReset("p@example.com").isSuccess)

        val repo2 = RemoteAuthRepository(storage, baseUrl = baseUrl)
        assertTrue(repo2.confirmResetCode("111222").isSuccess)

        val repo3 = RemoteAuthRepository(storage, baseUrl = baseUrl)
        assertTrue(repo3.resetPassword("newpass123").isSuccess)
        assertNull(storage.pendingResetToken)
        assertNull(storage.pendingResetEmail)
    }

    @Test
    fun signOutLocallyCapturesSessionBeforeAsyncRevoke() = runBlocking {
        val storage = InMemoryAuthStorage(sessionId = "sess-old", email = "a@b.ru", role = UserRole.Owner)
        handler = { req, ex ->
            assertEquals("sess-old", req.sessionHeader)
            respond(ex, 204)
        }
        val repo = RemoteAuthRepository(storage, baseUrl = baseUrl)
        val captured = repo.signOutLocally()
        assertEquals("sess-old", captured)
        assertNull(storage.sessionId)
        assertNull(repo.account.value)

        storage.sessionId = "sess-new"
        storage.email = "b@b.ru"
        storage.role = UserRole.Volunteer
        repo.revokeSession(captured!!)
        assertEquals("sess-new", storage.sessionId)
        assertFalse(requests.isEmpty())
    }

    @Test
    fun updateAvatarUploadsDeletesAndSkipsUnchangedRemoteUrl() = runBlocking {
        val synced = mutableListOf<AuthUser?>()
        val storage = InMemoryAuthStorage(sessionId = "sess-ava", email = "a@b.ru", role = UserRole.Owner)
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x10)
        handler = { req, ex ->
            when {
                req.method == "PUT" && req.path == "/users/me/avatar" -> respond(
                    ex,
                    200,
                    """{"id":5,"fullName":"Иван Иванов","email":"a@b.ru","phone":"9161234567","role":"OWNER","createdAt":"2026-01-10","hasAvatar":true,"avatarVersion":1}"""
                )
                req.method == "DELETE" && req.path == "/users/me/avatar" -> respond(
                    ex,
                    200,
                    """{"id":5,"fullName":"Иван Иванов","email":"a@b.ru","phone":"9161234567","role":"OWNER","createdAt":"2026-01-10","hasAvatar":false,"avatarVersion":2}"""
                )
                else -> respond(ex, 404)
            }
        }
        val repo = RemoteAuthRepository(
            storage = storage,
            baseUrl = baseUrl,
            onUserChanged = { synced.add(it) },
            photoBytesReader = { uri -> if (uri == "file:///tmp/ava.jpg") jpegBytes else null }
        )

        assertTrue(repo.updateAvatar("file:///tmp/ava.jpg").isSuccess)
        assertEquals("$baseUrl/users/5/avatar?v=1", synced.last()?.avatarUri)
        assertEquals(1, requests.size)

        assertTrue(repo.updateAvatar("$baseUrl/users/5/avatar?v=1").isSuccess)
        assertEquals(1, requests.size)

        assertTrue(repo.updateAvatar(null).isSuccess)
        assertNull(synced.last()?.avatarUri)
        assertEquals("DELETE", requests.last().method)
    }
}
