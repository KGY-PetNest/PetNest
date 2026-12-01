package com.example.pet.data.repository

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

private class RecordedPushCall(
    val method: String,
    val path: String,
    val query: String?,
    val sessionHeader: String?,
    val body: String
)

class RemotePushRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedPushCall>()
    private var handler: (RecordedPushCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 204)
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val recorded = RecordedPushCall(
                method = ex.requestMethod,
                path = ex.requestURI.path,
                query = ex.requestURI.query,
                sessionHeader = ex.requestHeaders.getFirst("X-Session-Id"),
                body = body
            )
            calls.add(recorded)
            handler(recorded, ex)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun respond(ex: HttpExchange, code: Int, body: String = "") {
        if (body.isNotEmpty()) ex.responseHeaders.add("Content-Type", "application/json")
        val bytes = body.toByteArray()
        if (bytes.isEmpty()) {
            ex.sendResponseHeaders(code, -1)
        } else {
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
    }

    @Test
    fun `registerToken and unregister with explicit session work cleanly`() = runBlocking {
        var storedToken: String? = null
        var activeSession: String? = "sid-active"
        val repo = RemotePushRepository(
            api = ApiClient(baseUrl) { activeSession },
            tokenReader = { storedToken },
            tokenWriter = { storedToken = it }
        )

        assertTrue(repo.registerToken("fcm-token+1/2").isSuccess)
        val regCall = calls.single()
        assertEquals("PUT", regCall.method)
        assertEquals("/push/token", regCall.path)
        assertEquals("sid-active", regCall.sessionHeader)
        assertEquals("fcm-token+1/2", JSONObject(regCall.body).getString("token"))
        assertEquals("fcm-token+1/2", storedToken)

        activeSession = null
        assertTrue(repo.unregister("sid-logout").isSuccess)
        val unregCall = calls.last()
        assertEquals("DELETE", unregCall.method)
        assertEquals("/push/token", unregCall.path)
        assertTrue(unregCall.query?.startsWith("token=") == true)
        assertEquals("sid-logout", unregCall.sessionHeader)
        assertNull(storedToken)
    }

    @Test
    fun `unregister returns failure on server error and succeeds when missing session`() = runBlocking {
        var storedToken: String? = "tok-2"
        val repo = RemotePushRepository(
            api = ApiClient(baseUrl) { null },
            tokenReader = { storedToken },
            tokenWriter = { storedToken = it }
        )

        assertTrue(repo.unregister().isSuccess)
        assertTrue(calls.isEmpty())

        handler = { _, ex -> respond(ex, 500, """{"errors":["Ошибка сервера"]}""") }
        assertTrue(repo.unregister("sid-err").isFailure)
        assertEquals("tok-2", storedToken)
    }
}
