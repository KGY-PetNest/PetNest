package com.example.pet.data.repository

import com.example.pet.data.Pet
import com.example.pet.data.PetKind
import com.example.pet.data.PetTrait
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.decodeBase64
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

private class RecordedPetCall(
    val method: String,
    val path: String,
    val sessionHeader: String?,
    val body: String
)

class RemotePetRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedPetCall>()
    private var handler: (RecordedPetCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val recorded = RecordedPetCall(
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
    fun `refresh loads owner pets and maps photo url with version`() = runBlocking {
        handler = { _, ex ->
            respond(
                ex,
                200,
                """
                [
                  {
                    "id": 7,
                    "name": "Барсик",
                    "animal": "Британский кот",
                    "kind": "CAT",
                    "age": 0,
                    "traits": ["CALM", "SPECIAL_DIET"],
                    "traitsOther": "не любит шум",
                    "features": "Кормить сухим кормом 2 раза в день",
                    "hasPhoto": true,
                    "photoVersion": 3
                  },
                  {
                    "id": 8,
                    "name": "Рекс",
                    "animal": "Овчарка",
                    "kind": "DOG",
                    "age": 4,
                    "traits": [],
                    "traitsOther": "",
                    "features": "Гуляем утром и вечером по часу",
                    "hasPhoto": false,
                    "photoVersion": 0
                  }
                ]
                """.trimIndent()
            )
        }

        val repo = RemotePetRepository(ApiClient(baseUrl) { "sid-1" })
        val result = repo.refresh()

        assertTrue(result.isSuccess)
        assertEquals("GET", calls.single().method)
        assertEquals("/pets", calls.single().path)
        assertEquals("sid-1", calls.single().sessionHeader)
        assertEquals(2, repo.pets.value.size)

        val barsik = repo.pets.value[0]
        assertEquals("7", barsik.id)
        assertEquals("Барсик", barsik.name)
        assertEquals(PetKind.Cat, barsik.kind)
        assertEquals(0, barsik.age)
        assertEquals(listOf(PetTrait.Calm, PetTrait.SpecialDiet), barsik.traits)
        assertEquals("$baseUrl/pets/7/photo?v=3", barsik.photoUri)
        assertNull(repo.pets.value[1].photoUri)
    }

    @Test
    fun `create sends base64 photo returns server id and notifies sync listener`() = runBlocking {
        val synced = mutableListOf<Pet>()
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01, 0x02)
        handler = { _, ex ->
            respond(
                ex,
                201,
                """
                {
                  "id": 42,
                  "name": "Мурка",
                  "animal": "Кошка",
                  "kind": "CAT",
                  "age": 2,
                  "traits": ["NOT_NEUTERED"],
                  "traitsOther": "",
                  "features": "Ласковая кошка, спит на пледе",
                  "photo": null,
                  "photoContentType": null,
                  "hasPhoto": true,
                  "photoVersion": 1
                }
                """.trimIndent()
            )
        }

        val repo = RemotePetRepository(
            api = ApiClient(baseUrl) { "sid-2" },
            photoBytesReader = { uri -> if (uri == "file:///tmp/cat.jpg") jpegBytes else null },
            onPetSynced = { synced.add(it) }
        )

        val saved = repo.save(
            Pet(
                id = "",
                name = "Мурка",
                animal = "Кошка",
                age = 2,
                traits = listOf(PetTrait.NotNeutered),
                features = "Ласковая кошка, спит на пледе",
                photoUri = "file:///tmp/cat.jpg",
                kind = PetKind.Cat,
                traitsOther = ""
            )
        )

        assertTrue(saved.isSuccess)
        val pet = saved.getOrThrow()
        assertEquals("42", pet.id)
        assertEquals("$baseUrl/pets/42/photo?v=1", pet.photoUri)
        assertEquals(listOf(pet), repo.pets.value)
        assertEquals(listOf(pet), synced)

        val sent = JSONObject(calls.single().body)
        assertEquals("POST", calls.single().method)
        assertEquals("/pets", calls.single().path)
        assertFalse(sent.getBoolean("noTraits"))
        assertFalse(sent.getBoolean("removePhoto"))
        assertEquals(jpegBytes.toList(), sent.getString("photo").decodeBase64()!!.toByteArray().toList())
    }

    @Test
    fun `update keeps remote photo when unchanged and clears photo when removed`() = runBlocking {
        var step = 0
        handler = { _, ex ->
            step += 1
            val version = if (step == 1) 1 else 2
            val hasPhoto = step == 1
            respond(
                ex,
                200,
                """
                {
                  "id": 15,
                  "name": "Том",
                  "animal": "Кот",
                  "kind": "CAT",
                  "age": 5,
                  "traits": [],
                  "traitsOther": "",
                  "features": "Спокойный кот любит тишину",
                  "photo": null,
                  "photoContentType": null,
                  "hasPhoto": $hasPhoto,
                  "photoVersion": $version
                }
                """.trimIndent()
            )
        }

        val repo = RemotePetRepository(ApiClient(baseUrl) { "sid-3" })

        val keepResult = repo.save(
            Pet(
                id = "15",
                name = "Том",
                animal = "Кот",
                age = 5,
                traits = emptyList(),
                features = "Спокойный кот любит тишину",
                photoUri = "$baseUrl/pets/15/photo?v=1",
                kind = PetKind.Cat
            )
        )
        assertTrue(keepResult.isSuccess)
        val keepJson = JSONObject(calls[0].body)
        assertEquals("PUT", calls[0].method)
        assertEquals("/pets/15", calls[0].path)
        assertTrue(keepJson.isNull("photo"))
        assertFalse(keepJson.getBoolean("removePhoto"))
        assertTrue(keepJson.getBoolean("noTraits"))

        val removeResult = repo.save(keepResult.getOrThrow().copy(photoUri = null))
        assertTrue(removeResult.isSuccess)
        assertNull(removeResult.getOrThrow().photoUri)
        val removeJson = JSONObject(calls[1].body)
        assertTrue(removeJson.isNull("photo"))
        assertTrue(removeJson.getBoolean("removePhoto"))
    }

    @Test
    fun `delete maps 409 PET_IN_USE to PetInUseException and 204 removes pet`() = runBlocking {
        handler = { req, ex ->
            when {
                req.method == "GET" -> respond(
                    ex,
                    200,
                    """[{"id":5,"name":"Кеша","animal":"Попугай","kind":"BIRD","age":1,"traits":["CALM"],"traitsOther":"","features":"Любит зеркальце и яблоки","hasPhoto":false,"photoVersion":0}]"""
                )
                req.path == "/pets/5" && req.method == "DELETE" && calls.count { it.method == "DELETE" } == 1 ->
                    respond(ex, 409, """{"errors":["У питомца есть активная заявка"],"code":"PET_IN_USE"}""")
                else -> respond(ex, 204)
            }
        }

        val repo = RemotePetRepository(ApiClient(baseUrl) { "sid-4" })
        repo.refresh()
        assertEquals(1, repo.pets.value.size)

        val blocked = repo.delete("5")
        assertTrue(blocked.exceptionOrNull() is PetInUseException)
        assertEquals(1, repo.pets.value.size)

        val deleted = repo.delete("5")
        assertTrue(deleted.isSuccess)
        assertTrue(repo.pets.value.isEmpty())
    }
}
