package com.example.pet.data.repository

import com.example.pet.data.AcceptedPet
import com.example.pet.data.CareFormat
import com.example.pet.data.HomeConditionType
import com.example.pet.data.Volunteer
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

private class RecordedVolunteerCall(
    val method: String,
    val path: String,
    val sessionHeader: String?,
    val body: String
)

class RemoteVolunteerRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedVolunteerCall>()
    private var handler: (RecordedVolunteerCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val recorded = RecordedVolunteerCall(
                method = ex.requestMethod,
                path = ex.requestURI.path,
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
    }

    @Test
    fun `refreshMe update and loadVolunteer sync volunteers state cleanly`() = runBlocking {
        handler = { req, ex ->
            when {
                req.method == "GET" && req.path == "/volunteers/me" -> respond(
                    ex,
                    200,
                    """
                    {
                      "id": 11,
                      "name": "Петрова Мария Ивановна",
                      "experience": "3 года",
                      "about": "Люблю животных и аккуратно соблюдаю режим",
                      "homeConditions": ["APARTMENT", "WINDOW_NETS", "CAN_GIVE_MEDICATION"],
                      "acceptedPets": ["CATS", "SMALL_DOGS"],
                      "phone": "9267654321",
                      "completedCount": 4,
                      "joinedAt": "2026-01-10",
                      "formats": ["AT_VOLUNTEER", "AT_OWNER"],
                      "homeConditionsOther": "тихий двор",
                      "acceptedPetsOther": ""
                    }
                    """.trimIndent()
                )
                req.method == "PUT" && req.path == "/volunteers/me" -> respond(
                    ex,
                    200,
                    """
                    {
                      "id": 11,
                      "name": "Петрова Мария Ивановна",
                      "experience": "4 года",
                      "about": "Обновлённое описание опыта ухода за кошками",
                      "homeConditions": ["HOUSE", "CAN_WALK"],
                      "acceptedPets": ["CATS", "OTHER"],
                      "phone": "9267654321",
                      "completedCount": 4,
                      "joinedAt": "2026-01-10",
                      "formats": ["AT_VOLUNTEER"],
                      "homeConditionsOther": "",
                      "acceptedPetsOther": "хорьки"
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/volunteers/22" -> respond(
                    ex,
                    200,
                    """
                    {
                      "id": 22,
                      "name": "Иванов Алексей Петрович",
                      "experience": "5 лет",
                      "about": "Частный дом с огороженным двором",
                      "homeConditions": ["HOUSE", "YARD"],
                      "acceptedPets": ["LARGE_DOGS"],
                      "phone": "",
                      "completedCount": 7,
                      "joinedAt": "2025-11-01",
                      "formats": ["AT_VOLUNTEER"],
                      "homeConditionsOther": "",
                      "acceptedPetsOther": "",
                      "hasAvatar": true,
                      "avatarVersion": 3
                    }
                    """.trimIndent()
                )
                else -> respond(ex, 404, """{"errors":["Волонтёр не найден"]}""")
            }
        }

        val repo = RemoteVolunteerRepository(ApiClient(baseUrl) { "sid-v1" })
        repo.setCurrentVolunteer("11", "Петрова Мария Ивановна", "9267654321", LocalDate.of(2026, 1, 10))
        assertEquals("11", repo.currentVolunteerId)

        val meResult = repo.refreshMe()
        assertTrue(meResult.isSuccess)
        val me = repo.volunteers.value.single()
        assertEquals("3 года", me.experience)
        assertEquals(listOf(HomeConditionType.Apartment, HomeConditionType.WindowNets, HomeConditionType.CanGiveMedication), me.homeConditions)
        assertEquals(listOf(AcceptedPet.Cats, AcceptedPet.SmallDogs), me.acceptedPets)
        assertEquals(4, me.completedCount)
        assertEquals(LocalDate.of(2026, 1, 10), me.joinedAt)

        val updated = me.copy(
            experience = "4 года",
            about = "Обновлённое описание опыта ухода за кошками",
            homeConditions = listOf(HomeConditionType.House, HomeConditionType.CanWalk),
            acceptedPets = listOf(AcceptedPet.Cats, AcceptedPet.Other),
            formats = listOf(CareFormat.AtVolunteer),
            homeConditionsOther = "",
            acceptedPetsOther = "хорьки"
        )
        assertTrue(repo.update(updated).isSuccess)
        val putBody = JSONObject(calls[1].body)
        assertEquals("4 года", putBody.getString("experience"))
        assertEquals("AT_VOLUNTEER", putBody.getJSONArray("formats").getString(0))
        assertEquals("4 года", repo.volunteers.value.single().experience)

        val other = repo.loadVolunteer("22")
        assertTrue(other.isSuccess)
        assertEquals(2, repo.volunteers.value.size)
        assertEquals("22", other.getOrThrow().id)
        assertEquals("$baseUrl/users/22/avatar?v=3", other.getOrThrow().avatarUri)

        val missing = repo.loadVolunteer("999")
        assertTrue(missing.isFailure)

        repo.reset()
        assertTrue(repo.volunteers.value.isEmpty())
        assertEquals("", repo.currentVolunteerId)
    }
}
