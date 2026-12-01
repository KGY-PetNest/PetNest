package com.example.pet.data.repository

import com.example.pet.data.OwnerProfile
import com.example.pet.data.ReportReason
import com.example.pet.data.Review
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.time.LocalDate

private class RecordedReviewCall(
    val method: String,
    val path: String,
    val body: String
)

class RemoteReviewRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedReviewCall>()
    private var handler: (RecordedReviewCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val recorded = RecordedReviewCall(ex.requestMethod, ex.requestURI.path, body)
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

    private fun reviewJson(
        id: Long = 5,
        volunteerId: Long = 11,
        requestId: Long = 91,
        authorId: Long = 10,
        authorName: String = "Анна И.",
        volunteerName: String = "Мария П.",
        rating: Int = 5
    ): String = """
        {
          "id": $id,
          "volunteerId": $volunteerId,
          "requestId": $requestId,
          "authorId": $authorId,
          "authorName": "$authorName",
          "volunteerName": "$volunteerName",
          "rating": $rating,
          "text": "Очень внимательный и заботливый волонтёр",
          "date": "2026-11-29",
          "authorJoinedAt": "2026-02-01",
          "authorCompletedCount": 3,
          "authorHasAvatar": true,
          "authorAvatarVersion": 5
        }
    """.trimIndent()

    @Test
    fun `loadForVolunteer refreshMine add duplicate and report work cleanly`() = runBlocking {
        var allowCreate = true
        handler = { req, ex ->
            when {
                req.method == "GET" && req.path == "/reviews/mine" ->
                    respond(ex, 200, "[${reviewJson(id = 1, requestId = 10)}]")
                req.method == "GET" && req.path == "/volunteers/11/reviews" ->
                    respond(ex, 200, "[${reviewJson(id = 5, volunteerId = 11, requestId = 91, authorId = 10)}]")
                req.method == "GET" && req.path == "/owners/10/reviews" ->
                    respond(ex, 200, "[${reviewJson(id = 6, volunteerId = 12, requestId = 92, authorId = 10)}]")
                req.method == "POST" && req.path == "/reviews" ->
                    if (allowCreate) respond(ex, 201, reviewJson(id = 7, volunteerId = 11, requestId = 93))
                    else respond(ex, 409, """{"errors":["Уже оставлен"],"code":"REVIEW_EXISTS"}""")
                req.method == "POST" && req.path == "/reviews/5/report" -> respond(ex, 204)
                else -> respond(ex, 404, """{"errors":["not found"]}""")
            }
        }

        val discoveredOwners = mutableListOf<OwnerProfile>()
        val repo = RemoteReviewRepository(
            api = ApiClient(baseUrl) { "sid-rev" },
            onOwnersLoaded = { discoveredOwners.addAll(it) }
        )

        assertTrue(repo.refreshMine().isSuccess)
        assertEquals("10", repo.reviews.value.single().requestId)

        discoveredOwners.clear()
        assertTrue(repo.loadForVolunteer("11").isSuccess)
        assertEquals(1, discoveredOwners.size)
        assertEquals("10", discoveredOwners.single().id)
        assertEquals("Анна И.", discoveredOwners.single().name)
        assertEquals(3, discoveredOwners.single().completedCount)
        assertEquals("$baseUrl/users/10/avatar?v=5", discoveredOwners.single().avatarUri)
        assertTrue(repo.reviews.value.any { it.id == "5" && it.volunteerName == "Мария П." })

        assertTrue(repo.loadForOwner("10").isSuccess)
        assertTrue(repo.reviews.value.any { it.id == "6" && it.authorId == "10" })

        val draft = Review(
            id = "",
            volunteerId = "11",
            requestId = "93",
            authorName = "",
            rating = 5,
            text = "Очень внимательный и заботливый волонтёр",
            date = LocalDate.now()
        )
        assertTrue(repo.add(draft).isSuccess)
        val postBody = JSONObject(calls.last().body)
        assertEquals(93L, postBody.getLong("requestId"))
        assertEquals(5, postBody.getInt("rating"))
        assertTrue(repo.reviews.value.any { it.id == "7" && it.requestId == "93" })

        allowCreate = false
        assertTrue(repo.add(draft).isFailure)

        assertTrue(repo.report("5", ReportReason.Fake, "Подозрительный текст").isSuccess)
        val reportJson = JSONObject(calls.last().body)
        assertEquals("FAKE", reportJson.getString("reason"))

        repo.reset()
        assertTrue(repo.reviews.value.isEmpty())
    }
}
