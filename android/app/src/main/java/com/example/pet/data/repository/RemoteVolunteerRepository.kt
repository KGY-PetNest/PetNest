package com.example.pet.data.repository

import com.example.pet.data.AcceptedPet
import com.example.pet.data.CareFormat
import com.example.pet.data.HomeConditionType
import com.example.pet.data.Volunteer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class RemoteVolunteerRepository(
    private val api: ApiClient
) : VolunteerRepository {
    private val state = MutableStateFlow<List<Volunteer>>(emptyList())
    private val refreshMutex = Mutex()

    @Volatile
    private var loaded = false

    @Volatile
    private var myId: String = ""

    override val currentVolunteerId: String
        get() = myId

    override val volunteers: StateFlow<List<Volunteer>> = state.asStateFlow()

    override suspend fun ensureLoaded(): Result<Unit> {
        if (myId.isBlank() || loaded) return Result.success(Unit)
        return refreshMutex.withLock {
            if (loaded) Result.success(Unit) else fetchMe()
        }
    }

    override suspend fun refreshMe(): Result<Unit> = refreshMutex.withLock {
        fetchMe()
    }

    override suspend fun loadVolunteer(id: String): Result<Volunteer> = runNetworkCall {
        val response = api.send("GET", "/volunteers/$id")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val parsed = parseVolunteer(JSONObject(response.body), api.baseUrl)
        upsert(parsed)
        parsed
    }

    override suspend fun update(volunteer: Volunteer): Result<Unit> = runNetworkCall {
        val body = JSONObject()
            .put("experience", volunteer.experience)
            .put("about", volunteer.about)
            .put("formats", JSONArray(volunteer.formats.map { it.toWireName() }))
            .put("homeConditions", JSONArray(volunteer.homeConditions.map { it.toWireName() }))
            .put("homeConditionsOther", volunteer.homeConditionsOther)
            .put("acceptedPets", JSONArray(volunteer.acceptedPets.map { it.toWireName() }))
            .put("acceptedPetsOther", volunteer.acceptedPetsOther)

        val response = api.send("PUT", "/volunteers/me", body)
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val saved = parseVolunteer(JSONObject(response.body), api.baseUrl)
        upsert(saved)
        loaded = true
    }

    fun setCurrentVolunteer(
        id: String,
        name: String,
        phone: String,
        joinedAt: LocalDate?,
        avatarUri: String? = null
    ) {
        myId = id
        if (id.isBlank()) return
        state.update { list ->
            val existing = list.firstOrNull { it.id == id }
            if (existing != null) {
                list.map {
                    if (it.id == id) {
                        it.copy(
                            name = name,
                            phone = phone,
                            avatarUri = avatarUri,
                            joinedAt = joinedAt ?: it.joinedAt
                        )
                    } else {
                        it
                    }
                }
            } else {
                list + Volunteer(
                    id = id,
                    name = name,
                    experience = "",
                    about = "",
                    homeConditions = emptyList(),
                    acceptedPets = emptyList(),
                    avatarUri = avatarUri,
                    phone = phone,
                    joinedAt = joinedAt ?: LocalDate.now()
                )
            }
        }
    }

    fun upsertAll(items: List<Volunteer>) {
        if (items.isEmpty()) return
        val byId = items.associateBy { it.id }
        state.update { list ->
            val updated = list.map { byId[it.id] ?: it }
            val existingIds = updated.mapTo(HashSet()) { it.id }
            val added = items.filter { it.id !in existingIds }
            updated + added
        }
    }

    fun reset() {
        loaded = false
        myId = ""
        state.value = emptyList()
    }

    private suspend fun fetchMe(): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/volunteers/me")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val parsed = parseVolunteer(JSONObject(response.body), api.baseUrl)
        myId = parsed.id
        upsert(parsed)
        loaded = true
    }

    private fun upsert(volunteer: Volunteer) {
        upsertAll(listOf(volunteer))
    }

    companion object {
        fun parseVolunteer(json: JSONObject, baseUrl: String = ""): Volunteer {
            val id = json.getLong("id").toString()
            val joinedText = json.optStringOrEmpty("joinedAt")
            val joined = joinedText.takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: LocalDate.now()
            val hasAvatar = json.optBoolean("hasAvatar", false)
            val avatarVersion = json.optLong("avatarVersion", if (hasAvatar) 1L else 0L)
            val avatarUri = if (hasAvatar && baseUrl.isNotBlank()) {
                "$baseUrl/users/$id/avatar?v=$avatarVersion"
            } else {
                null
            }
            return Volunteer(
                id = id,
                name = json.getString("name"),
                experience = json.optStringOrEmpty("experience"),
                about = json.optStringOrEmpty("about"),
                homeConditions = json.getJSONArray("homeConditions").toStringList()
                    .map { parseWireEnum<HomeConditionType>(it) },
                acceptedPets = json.getJSONArray("acceptedPets").toStringList()
                    .map { parseWireEnum<AcceptedPet>(it) },
                avatarUri = avatarUri,
                phone = json.optStringOrEmpty("phone"),
                completedCount = json.optInt("completedCount", 0),
                joinedAt = joined,
                formats = json.getJSONArray("formats").toStringList()
                    .map { parseWireEnum<CareFormat>(it) },
                homeConditionsOther = json.optStringOrEmpty("homeConditionsOther"),
                acceptedPetsOther = json.optStringOrEmpty("acceptedPetsOther")
            )
        }
    }
}
