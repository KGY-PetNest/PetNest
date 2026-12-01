package com.example.pet.data.repository

import com.example.pet.data.Pet
import com.example.pet.data.PetKind
import com.example.pet.data.PetTrait
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

class RemotePetRepository(
    private val api: ApiClient,
    private val photoBytesReader: (String) -> ByteArray? = { null },
    private val onPetSynced: (Pet) -> Unit = {}
) : PetRepository {
    private val state = MutableStateFlow<List<Pet>>(emptyList())
    private val refreshMutex = Mutex()

    @Volatile
    private var loaded = false

    override val pets: StateFlow<List<Pet>> = state.asStateFlow()

    override suspend fun ensureLoaded(): Result<Unit> {
        if (loaded) return Result.success(Unit)
        return refreshMutex.withLock {
            if (loaded) Result.success(Unit) else fetchPets()
        }
    }

    override suspend fun refresh(): Result<Unit> = refreshMutex.withLock {
        fetchPets()
    }

    override suspend fun save(pet: Pet): Result<Pet> = runNetworkCall {
        val isUpdate = pet.id.isNotBlank()
        val uri = pet.photoUri
        val isRemoteUri = uri != null && (uri.startsWith("http://") || uri.startsWith("https://"))
        val photoBase64 = if (uri != null && !isRemoteUri) {
            val bytes = photoBytesReader(uri)
                ?: throw IllegalStateException("Не удалось прочитать выбранное фото")
            ByteString.of(*bytes).base64()
        } else {
            null
        }
        val body = JSONObject()
            .put("name", pet.name)
            .put("animal", pet.animal)
            .put("kind", pet.kind.toWireName())
            .put("age", pet.age)
            .put("noTraits", pet.traits.isEmpty() && pet.traitsOther.isBlank())
            .put("traits", JSONArray(pet.traits.map { it.toWireName() }))
            .put("traitsOther", pet.traitsOther)
            .put("features", pet.features)
            .put("photo", photoBase64 ?: JSONObject.NULL)
            .put("removePhoto", isUpdate && uri == null)

        val response = if (isUpdate) {
            api.send("PUT", "/pets/${pet.id}", body)
        } else {
            api.send("POST", "/pets", body)
        }
        val expected = if (isUpdate) 200 else 201
        if (response.code != expected) {
            throw Exception(api.errorText(response))
        }
        val saved = parsePet(JSONObject(response.body))
        state.update { list ->
            if (list.any { it.id == saved.id }) {
                list.map { if (it.id == saved.id) saved else it }
            } else {
                list + saved
            }
        }
        loaded = true
        onPetSynced(saved)
        saved
    }

    override suspend fun delete(petId: String): Result<Unit> = runNetworkCall {
        val response = api.send("DELETE", "/pets/$petId")
        when (response.code) {
            204 -> state.update { list -> list.filterNot { it.id == petId } }
            409 -> throw PetInUseException()
            else -> throw Exception(api.errorText(response))
        }
    }

    fun reset() {
        loaded = false
        state.value = emptyList()
    }

    private suspend fun fetchPets(): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/pets")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val array = JSONArray(response.body)
        val parsed = (0 until array.length()).map { parsePet(array.getJSONObject(it)) }
        state.value = parsed
        loaded = true
    }

    private fun parsePet(json: JSONObject): Pet {
        val id = json.getLong("id").toString()
        val hasPhoto = json.optBoolean("hasPhoto", !json.isNull("photo"))
        val photoVersion = json.optLong("photoVersion", if (hasPhoto) 1L else 0L)
        return Pet(
            id = id,
            name = json.getString("name"),
            animal = json.getString("animal"),
            age = json.getInt("age"),
            traits = json.getJSONArray("traits").toStringList().map { parseWireEnum<PetTrait>(it) },
            features = json.getString("features"),
            photoUri = if (hasPhoto) "${api.baseUrl}/pets/$id/photo?v=$photoVersion" else null,
            kind = parseWireEnum<PetKind>(json.getString("kind")),
            traitsOther = json.optStringOrEmpty("traitsOther")
        )
    }
}
