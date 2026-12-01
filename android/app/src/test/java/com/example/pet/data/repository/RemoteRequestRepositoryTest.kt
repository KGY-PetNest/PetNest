package com.example.pet.data.repository

import com.example.pet.data.CareFormat
import com.example.pet.data.GeoPoint
import com.example.pet.data.Pet
import com.example.pet.data.PetKind
import com.example.pet.data.PetRequest
import com.example.pet.data.PetTrait
import com.example.pet.data.RequestStatus
import com.example.pet.data.UserRole
import com.example.pet.data.Volunteer
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.time.LocalDate

private class RecordedReqCall(
    val method: String,
    val path: String,
    val sessionHeader: String?,
    val body: String
)

class RemoteRequestRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedReqCall>()
    private var handler: (RecordedReqCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val recorded = RecordedReqCall(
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

    private fun sampleRequestJson(
        id: Long = 91,
        status: String = "OPEN",
        chosenVolunteerId: Long? = null,
        chosenVolunteerName: String? = null,
        ownerConfirmed: Boolean = false,
        volunteerConfirmed: Boolean = false,
        responderIds: String = "[]",
        favoriteIds: String = "[]"
    ): String = """
        {
          "id": $id,
          "petId": 7,
          "petName": "Барсик",
          "petAnimal": "Британский кот",
          "petKind": "CAT",
          "petAge": 0,
          "petTraits": ["CALM"],
          "petTraitsOther": "",
          "petFeatures": "Сухой корм 2 раза в день",
          "start": "2026-12-01",
          "end": "2026-12-05",
          "days": 5,
          "district": "Центральный",
          "address": "ул. Ленина, 10",
          "addressDetails": "кв. 5",
          "comment": "Заберу вечером в пятницу",
          "lat": null,
          "lon": null,
          "format": "AT_OWNER",
          "visitsPerDay": 2,
          "status": "$status",
          "hasPhoto": true,
          "photoVersion": 4,
          "ownerName": "Иван Иванов",
          "ownerPhone": "+79990001122",
          "chosenVolunteerId": ${chosenVolunteerId?.toString() ?: "null"},
          "chosenVolunteerName": ${chosenVolunteerName?.let { "\"$it\"" } ?: "null"},
          "ownerConfirmedCompletion": $ownerConfirmed,
          "volunteerConfirmedCompletion": $volunteerConfirmed,
          "responderIds": $responderIds,
          "favoriteIds": $favoriteIds
        }
    """.trimIndent()

    @Test
    fun `refreshOwner loads server requests responses and favorites`() = runBlocking {
        handler = { _, ex ->
            respond(ex, 200, "[${sampleRequestJson(responderIds = "[11, 12]", favoriteIds = "[12]")}]")
        }

        val repo = RemoteRequestRepository(ApiClient(baseUrl) { "sid-r1" })
        assertTrue(repo.ownerRequests.value.isEmpty())

        val result = repo.refreshOwner()
        assertTrue(result.isSuccess)
        assertEquals(listOf("11", "12"), repo.responses.value["91"])
        assertEquals(setOf("12"), repo.favorites.value["91"])

        val item = repo.ownerRequests.value.single()
        assertEquals("91", item.id)
        assertEquals("Британский кот, меньше года", item.petInfo)
        assertNull(item.location)
        assertEquals("$baseUrl/pets/7/photo?v=4", item.petPhotoUri)
    }

    @Test
    fun `save creates updates and maps 409 conflict codes`() = runBlocking {
        var mode = "create"
        handler = { _, ex ->
            when (mode) {
                "create" -> respond(ex, 201, sampleRequestJson(id = 105))
                "overlap" -> respond(ex, 409, """{"errors":["Даты пересекаются"],"code":"REQUEST_OVERLAP"}""")
                else -> respond(ex, 409, """{"errors":["Заявку уже нельзя изменить"],"code":"REQUEST_CLOSED"}""")
            }
        }

        val repo = RemoteRequestRepository(ApiClient(baseUrl) { "sid-r2" })
        val draft = PetRequest(
            id = "",
            petId = "7",
            title = "Барсик",
            petInfo = "Британский кот, меньше года",
            kind = PetKind.Cat,
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 5),
            district = "Центральный",
            address = "ул. Ленина, 10",
            comment = "Заберу вечером в пятницу",
            location = GeoPoint(55.75, 37.61),
            format = CareFormat.AtOwner,
            visitsPerDay = 2
        )

        assertTrue(repo.save(draft).isSuccess)
        assertEquals("105", repo.ownerRequests.value.single().id)

        mode = "overlap"
        assertTrue(repo.save(draft).exceptionOrNull() is RequestOverlapException)

        mode = "closed"
        assertTrue(repo.save(repo.ownerRequests.value.single()).exceptionOrNull() is RequestClosedException)
    }

    @Test
    fun `owner loadResponses chooseVolunteer confirmCompletion and toggleFavorite sync state`() = runBlocking {
        var failFavorite = false
        handler = { req, ex ->
            when {
                req.method == "GET" && req.path == "/requests" ->
                    respond(ex, 200, "[${sampleRequestJson(id = 91, responderIds = "[11]")}]")
                req.method == "GET" && req.path == "/requests/91/responses" -> respond(
                    ex,
                    200,
                    """
                    [
                      {
                        "id": 11,
                        "name": "Петрова Мария Ивановна",
                        "experience": "3 года",
                        "about": "Опыт с кошками и собаками",
                        "homeConditions": ["APARTMENT"],
                        "acceptedPets": ["CATS"],
                        "phone": "",
                        "completedCount": 2,
                        "joinedAt": "2026-01-10",
                        "formats": ["AT_VOLUNTEER"],
                        "homeConditionsOther": "",
                        "acceptedPetsOther": ""
                      }
                    ]
                    """.trimIndent()
                )
                req.method == "PUT" && req.path == "/requests/91/chosen-volunteer" -> {
                    val vId = JSONObject(req.body).opt("volunteerId")
                    if (vId == JSONObject.NULL) {
                        respond(ex, 200, sampleRequestJson(id = 91, status = "OPEN", responderIds = "[11]"))
                    } else {
                        respond(ex, 200, sampleRequestJson(id = 91, status = "VOLUNTEER_CHOSEN", chosenVolunteerId = 11, chosenVolunteerName = "Петрова Мария Ивановна", responderIds = "[11]"))
                    }
                }
                req.method == "POST" && req.path == "/requests/91/complete" ->
                    respond(ex, 200, sampleRequestJson(id = 91, status = "COMPLETED", chosenVolunteerId = 11, ownerConfirmed = true, volunteerConfirmed = true, responderIds = "[11]"))
                req.path == "/requests/91/favorites/11" ->
                    if (failFavorite) respond(ex, 500, """{"errors":["Ошибка"]}""") else respond(ex, 204)
                else -> respond(ex, 404, """{"errors":["not found"]}""")
            }
        }

        val loadedVolunteers = mutableListOf<Volunteer>()
        var completedVolunteerId: String? = null
        val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = RemoteRequestRepository(
            api = ApiClient(baseUrl) { "sid-r3" },
            scope = repoScope,
            onVolunteersLoaded = { loadedVolunteers.addAll(it) },
            onVolunteerCompleted = { completedVolunteerId = it }
        )

        repo.refreshOwner()
        assertTrue(repo.loadResponses("91").isSuccess)
        assertEquals(1, loadedVolunteers.size)
        assertEquals("11", loadedVolunteers.single().id)

        repo.toggleFavorite("91", "11")
        delay(80)
        assertEquals(setOf("11"), repo.favorites.value["91"])

        failFavorite = true
        repo.toggleFavorite("91", "11")
        delay(80)
        assertEquals(setOf("11"), repo.favorites.value["91"])

        assertTrue(repo.chooseVolunteer("91", "11").isSuccess)
        assertEquals(RequestStatus.VolunteerChosen, repo.ownerRequests.value.single().status)
        assertEquals("11", repo.ownerRequests.value.single().chosenVolunteerId)
        assertEquals("Петрова Мария Ивановна", repo.ownerRequests.value.single().chosenVolunteerName)

        assertTrue(repo.confirmCompletion("91", UserRole.Owner).isSuccess)
        assertEquals(RequestStatus.Completed, repo.ownerRequests.value.single().status)
        assertEquals("11", completedVolunteerId)
    }

    @Test
    fun `volunteer feed respond cancel withdraw and completion update feed state`() = runBlocking {
        var step = "initial"
        handler = { req, ex ->
            when {
                req.method == "GET" && req.path == "/feed" -> respond(
                    ex,
                    200,
                    """{"requests":[${sampleRequestJson(id = 77)}],"respondedIds":[]}"""
                )
                req.method == "POST" && req.path == "/feed/77/respond" ->
                    if (step == "closed") respond(ex, 409, """{"errors":["Закрыто"],"code":"REQUEST_CLOSED"}""") else respond(ex, 204)
                req.method == "DELETE" && req.path == "/feed/77/respond" -> respond(ex, 204)
                req.method == "POST" && req.path == "/feed/77/withdraw" ->
                    respond(ex, 200, sampleRequestJson(id = 77, status = "OPEN", chosenVolunteerId = null))
                req.method == "POST" && req.path == "/feed/77/complete" ->
                    respond(ex, 200, sampleRequestJson(id = 77, status = "VOLUNTEER_CHOSEN", chosenVolunteerId = 11, volunteerConfirmed = true))
                else -> respond(ex, 404, """{"errors":["not found"]}""")
            }
        }

        val repo = RemoteRequestRepository(ApiClient(baseUrl) { "sid-v2" })
        assertTrue(repo.refreshFeed().isSuccess)
        assertEquals(1, repo.feed.value.size)
        assertTrue(repo.respondedIds.value.isEmpty())

        assertTrue(repo.respond("77").isSuccess)
        assertTrue("77" in repo.respondedIds.value)

        assertTrue(repo.cancelResponse("77").isSuccess)
        assertFalse("77" in repo.respondedIds.value)

        step = "closed"
        assertTrue(repo.respond("77").exceptionOrNull() is RequestClosedException)

        step = "ok"
        assertTrue(repo.respond("77").isSuccess)
        assertTrue(repo.confirmCompletion("77", UserRole.Volunteer).isSuccess)
        assertTrue(repo.feed.value.single().volunteerConfirmedCompletion)

        assertTrue(repo.withdraw("77").isSuccess)
        assertFalse("77" in repo.respondedIds.value)
        assertNull(repo.feed.value.single().chosenVolunteerId)
        assertEquals(RequestStatus.Open, repo.feed.value.single().status)
    }

    @Test
    fun `syncPet updates open owner requests locally without touching completed ones`() = runBlocking {
        handler = { _, ex ->
            respond(
                ex,
                200,
                """[${sampleRequestJson(id = 1, status = "OPEN")},${sampleRequestJson(id = 2, status = "COMPLETED")}]"""
            )
        }

        val repo = RemoteRequestRepository(ApiClient(baseUrl) { "sid-r4" })
        repo.refreshOwner()
        repo.syncPet(
            Pet(
                id = "7",
                name = "Новое",
                animal = "Котик",
                age = 3,
                traits = listOf(PetTrait.Active),
                features = "Новое описание ухода",
                photoUri = "$baseUrl/pets/7/photo?v=2",
                kind = PetKind.Cat,
                traitsOther = "тихий"
            )
        )

        val openReq = repo.ownerRequests.value.first { it.id == "1" }
        val completedReq = repo.ownerRequests.value.first { it.id == "2" }
        assertEquals("Новое", openReq.title)
        assertEquals("Котик, 3 года", openReq.petInfo)
        assertEquals("$baseUrl/pets/7/photo?v=2", openReq.petPhotoUri)
        assertEquals("Барсик", completedReq.title)
    }
}
