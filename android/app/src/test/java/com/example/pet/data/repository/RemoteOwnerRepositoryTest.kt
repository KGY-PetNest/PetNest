package com.example.pet.data.repository

import com.example.pet.data.OwnerProfile
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.time.LocalDate

private class RecordedOwnerCall(
    val method: String,
    val path: String
)

class RemoteOwnerRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedOwnerCall>()
    private var handler: (RecordedOwnerCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val recorded = RecordedOwnerCall(ex.requestMethod, ex.requestURI.path)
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
    fun `loadOwner upsertAll and current owner combine state cleanly`() = runBlocking {
        handler = { req, ex ->
            if (req.method == "GET" && req.path == "/owners/10") {
                respond(
                    ex,
                    200,
                    """{"id":10,"name":"Иванова Анна Петровна","joinedAt":"2026-02-01","completedCount":3,"hasAvatar":true,"avatarVersion":2}"""
                )
            } else {
                respond(ex, 404, """{"errors":["Владелец не найден"]}""")
            }
        }

        val profiles = InMemoryProfileRepository()
        val requests = RemoteRequestRepository(ApiClient(baseUrl))
        val repo = RemoteOwnerRepository(ApiClient(baseUrl) { "sid-o1" }, profiles, requests)

        repo.setCurrentOwner("1")
        assertEquals("1", repo.currentOwnerId)

        val loaded = repo.loadOwner("10")
        assertTrue(loaded.isSuccess)
        assertEquals("Иванова Анна Петровна", loaded.getOrThrow().name)
        assertEquals(3, loaded.getOrThrow().completedCount)
        assertEquals(LocalDate.of(2026, 2, 1), loaded.getOrThrow().joinedAt)
        assertEquals("$baseUrl/users/10/avatar?v=2", loaded.getOrThrow().avatarUri)
        assertTrue(repo.owners.value.any { it.id == "10" })

        repo.upsertAll(
            listOf(OwnerProfile(id = "20", name = "Сидоров Пётр", joinedAt = LocalDate.of(2026, 3, 1), completedCount = 1))
        )
        assertTrue(repo.owners.value.any { it.id == "20" })

        assertTrue(repo.loadOwner("999").isFailure)

        repo.reset()
        assertEquals("", repo.currentOwnerId)
        assertTrue(repo.owners.value.isEmpty())
    }
}
