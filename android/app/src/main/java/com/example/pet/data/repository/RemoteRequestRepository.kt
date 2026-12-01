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
import com.example.pet.data.yearsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class RemoteRequestRepository(
    private val api: ApiClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val onVolunteersLoaded: (List<Volunteer>) -> Unit = {},
    private val onVolunteerCompleted: (String?) -> Unit = {}
) : RequestRepository {
    private val ownerState = MutableStateFlow<List<PetRequest>>(emptyList())
    private val feedState = MutableStateFlow<List<PetRequest>>(emptyList())
    private val respondedState = MutableStateFlow<Set<String>>(emptySet())
    private val responsesState = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private val favoritesState = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    private val ownerMutex = Mutex()
    private val feedMutex = Mutex()
    private val favoriteMutex = Mutex()

    @Volatile
    private var ownerLoaded = false

    @Volatile
    private var feedLoaded = false

    override val ownerRequests: StateFlow<List<PetRequest>> = ownerState.asStateFlow()
    override val feed: StateFlow<List<PetRequest>> = feedState.asStateFlow()
    override val respondedIds: StateFlow<Set<String>> = respondedState.asStateFlow()
    override val responses: StateFlow<Map<String, List<String>>> = responsesState.asStateFlow()
    override val favorites: StateFlow<Map<String, Set<String>>> = favoritesState.asStateFlow()

    override suspend fun ensureOwnerLoaded(): Result<Unit> {
        if (ownerLoaded) return Result.success(Unit)
        return ownerMutex.withLock {
            if (ownerLoaded) Result.success(Unit) else fetchOwnerRequests()
        }
    }

    override suspend fun refreshOwner(): Result<Unit> = ownerMutex.withLock {
        fetchOwnerRequests()
    }

    override suspend fun ensureFeedLoaded(): Result<Unit> {
        if (feedLoaded) return Result.success(Unit)
        return feedMutex.withLock {
            if (feedLoaded) Result.success(Unit) else fetchFeed()
        }
    }

    override suspend fun refreshFeed(): Result<Unit> = feedMutex.withLock {
        fetchFeed()
    }

    override suspend fun save(request: PetRequest): Result<Unit> = runNetworkCall {
        val petIdLong = request.petId.toLongOrNull()
            ?: throw IllegalArgumentException("Некорректный id питомца")
        val isUpdate = request.id.isNotBlank()
        val body = JSONObject()
            .put("petId", petIdLong)
            .put("start", request.start.toString())
            .put("end", request.end.toString())
            .put("district", request.district)
            .put("address", request.address)
            .put("addressDetails", request.addressDetails)
            .put("comment", request.comment)
            .put("lat", request.location?.lat ?: JSONObject.NULL)
            .put("lon", request.location?.lon ?: JSONObject.NULL)
            .put("format", request.format.toWireName())
            .put("visitsPerDay", request.visitsPerDay)

        val response = if (isUpdate) {
            api.send("PUT", "/requests/${request.id}", body)
        } else {
            api.send("POST", "/requests", body)
        }
        val expected = if (isUpdate) 200 else 201
        when (response.code) {
            expected -> Unit
            409 -> if (api.errorCode(response) == "REQUEST_CLOSED") {
                throw RequestClosedException()
            } else {
                throw RequestOverlapException()
            }
            else -> throw Exception(api.errorText(response))
        }

        val json = JSONObject(response.body)
        val saved = parseRequest(json)
        val (respIds, favIds) = parseOwnerResponseMeta(json)
        ownerState.update { list ->
            if (list.any { it.id == saved.id }) {
                list.map { if (it.id == saved.id) saved else it }
            } else {
                listOf(saved) + list
            }
        }
        responsesState.update { it + (saved.id to respIds) }
        favoritesState.update { it + (saved.id to favIds) }
        ownerLoaded = true
    }

    override suspend fun delete(requestId: String): Result<Unit> = runNetworkCall {
        val response = api.send("DELETE", "/requests/$requestId")
        when (response.code) {
            204 -> {
                ownerState.update { list -> list.filterNot { it.id == requestId } }
                responsesState.update { it - requestId }
                favoritesState.update { it - requestId }
            }
            409 -> if (api.errorCode(response) == "REQUEST_CLOSED") {
                throw RequestClosedException()
            } else {
                throw Exception(api.errorText(response))
            }
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun loadResponses(requestId: String): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/requests/$requestId/responses")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val array = JSONArray(response.body)
        val volunteers = (0 until array.length()).map {
            RemoteVolunteerRepository.parseVolunteer(array.getJSONObject(it), api.baseUrl)
        }
        onVolunteersLoaded(volunteers)
        responsesState.update { it + (requestId to volunteers.map { v -> v.id }) }
    }

    override suspend fun respond(requestId: String): Result<Unit> = runNetworkCall {
        val response = api.send("POST", "/feed/$requestId/respond", JSONObject())
        when (response.code) {
            204, 200 -> respondedState.update { it + requestId }
            409 -> throw RequestClosedException()
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun cancelResponse(requestId: String): Result<Unit> = runNetworkCall {
        val response = api.send("DELETE", "/feed/$requestId/respond")
        when (response.code) {
            204, 200 -> respondedState.update { it - requestId }
            409 -> throw RequestClosedException()
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun withdraw(requestId: String): Result<Unit> = runNetworkCall {
        val response = api.send("POST", "/feed/$requestId/withdraw", JSONObject())
        when (response.code) {
            200 -> Unit
            409 -> throw RequestClosedException()
            else -> throw Exception(api.errorText(response))
        }
        val updated = parseRequest(JSONObject(response.body))
        respondedState.update { it - requestId }
        upsertFeedRequest(updated)
    }

    override suspend fun chooseVolunteer(requestId: String, volunteerId: String?): Result<Unit> =
        runNetworkCall {
            val idValue: Any = volunteerId?.toLongOrNull() ?: JSONObject.NULL
            val response = api.send(
                "PUT",
                "/requests/$requestId/chosen-volunteer",
                JSONObject().put("volunteerId", idValue)
            )
            when (response.code) {
                200 -> Unit
                409 -> throw RequestClosedException()
                else -> throw Exception(api.errorText(response))
            }
            val updated = parseRequest(JSONObject(response.body))
            upsertOwnerRequest(updated)
        }

    override suspend fun confirmCompletion(requestId: String, role: UserRole): Result<Unit> =
        runNetworkCall {
            val path = when (role) {
                UserRole.Owner -> "/requests/$requestId/complete"
                UserRole.Volunteer -> "/feed/$requestId/complete"
            }
            val response = api.send("POST", path, JSONObject())
            when (response.code) {
                200 -> Unit
                409 -> throw RequestClosedException()
                else -> throw Exception(api.errorText(response))
            }
            val updated = parseRequest(JSONObject(response.body))
            when (role) {
                UserRole.Owner -> upsertOwnerRequest(updated)
                UserRole.Volunteer -> upsertFeedRequest(updated)
            }
            if (updated.status == RequestStatus.Completed) {
                onVolunteerCompleted(updated.chosenVolunteerId)
            }
        }

    override fun toggleFavorite(requestId: String, volunteerId: String) {
        val wasFavorite = volunteerId in favoritesState.value[requestId].orEmpty()
        val nowFavorite = !wasFavorite
        applyFavorite(requestId, volunteerId, nowFavorite)
        scope.launch {
            favoriteMutex.withLock {
                val method = if (nowFavorite) "PUT" else "DELETE"
                val result = runNetworkCall {
                    val response = api.send(method, "/requests/$requestId/favorites/$volunteerId")
                    if (response.code !in 200..299) {
                        throw Exception(api.errorText(response))
                    }
                }
                if (result.isFailure) {
                    applyFavorite(requestId, volunteerId, wasFavorite)
                }
            }
        }
    }

    fun syncPet(pet: Pet) {
        ownerState.update { list ->
            list.map {
                if (it.petId == pet.id && it.status != RequestStatus.Completed) it.withSyncedPet(pet) else it
            }
        }
    }

    fun syncOwnerMeta(name: String, phone: String) {
        ownerState.update { list ->
            list.map { it.copy(ownerName = name, ownerPhone = phone) }
        }
    }

    fun resetAll() {
        ownerLoaded = false
        feedLoaded = false
        ownerState.value = emptyList()
        feedState.value = emptyList()
        respondedState.value = emptySet()
        responsesState.value = emptyMap()
        favoritesState.value = emptyMap()
    }

    private suspend fun fetchOwnerRequests(): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/requests")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val array = JSONArray(response.body)
        val parsed = ArrayList<PetRequest>(array.length())
        val respMap = HashMap<String, List<String>>()
        val favMap = HashMap<String, Set<String>>()
        for (i in 0 until array.length()) {
            val json = array.getJSONObject(i)
            val request = parseRequest(json)
            val (respIds, favIds) = parseOwnerResponseMeta(json)
            parsed.add(request)
            respMap[request.id] = respIds
            if (favIds.isNotEmpty()) favMap[request.id] = favIds
        }
        ownerState.value = parsed
        responsesState.value = respMap
        favoritesState.value = favMap
        ownerLoaded = true
    }

    private suspend fun fetchFeed(): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/feed")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val root = JSONObject(response.body)
        val array = root.getJSONArray("requests")
        val parsed = (0 until array.length()).map { parseRequest(array.getJSONObject(it)) }
        val responded = root.getJSONArray("respondedIds").let { arr ->
            (0 until arr.length()).map { arr.getLong(it).toString() }.toSet()
        }
        feedState.value = parsed
        respondedState.value = responded
        feedLoaded = true
    }

    private fun upsertOwnerRequest(updated: PetRequest) {
        ownerState.update { list ->
            if (list.any { it.id == updated.id }) {
                list.map { if (it.id == updated.id) updated else it }
            } else {
                listOf(updated) + list
            }
        }
    }

    private fun upsertFeedRequest(updated: PetRequest) {
        feedState.update { list ->
            if (list.any { it.id == updated.id }) {
                list.map { if (it.id == updated.id) updated else it }
            } else {
                listOf(updated) + list
            }
        }
    }

    private fun applyFavorite(requestId: String, volunteerId: String, favorite: Boolean) {
        favoritesState.update { map ->
            val current = map[requestId].orEmpty()
            val updated = if (favorite) current + volunteerId else current - volunteerId
            if (updated.isEmpty()) map - requestId else map + (requestId to updated)
        }
    }

    private fun parseOwnerResponseMeta(json: JSONObject): Pair<List<String>, Set<String>> {
        val respArr = json.optJSONArray("responderIds")
        val favArr = json.optJSONArray("favoriteIds")
        val resp = if (respArr != null) {
            (0 until respArr.length()).map { respArr.getLong(it).toString() }
        } else {
            emptyList()
        }
        val fav = if (favArr != null) {
            (0 until favArr.length()).map { favArr.getLong(it).toString() }.toSet()
        } else {
            emptySet()
        }
        return resp to fav
    }

    private fun parseRequest(json: JSONObject): PetRequest {
        val petId = json.getLong("petId").toString()
        val hasPhoto = json.optBoolean("hasPhoto", false)
        val photoVersion = json.optLong("photoVersion", if (hasPhoto) 1L else 0L)
        val lat = json.optDoubleOrNull("lat")
        val lon = json.optDoubleOrNull("lon")
        val petAnimal = json.getString("petAnimal")
        val petAge = json.getInt("petAge")
        val chosenId = if (json.has("chosenVolunteerId") && !json.isNull("chosenVolunteerId")) {
            json.getLong("chosenVolunteerId").toString()
        } else {
            null
        }
        val chosenName = json.optStringOrEmpty("chosenVolunteerName").ifBlank { null }
        return PetRequest(
            id = json.getLong("id").toString(),
            petId = petId,
            title = json.getString("petName"),
            petInfo = "$petAnimal, ${yearsText(petAge)}",
            kind = parseWireEnum<PetKind>(json.getString("petKind")),
            start = LocalDate.parse(json.getString("start")),
            end = LocalDate.parse(json.getString("end")),
            district = json.optStringOrEmpty("district"),
            address = json.getString("address"),
            comment = json.getString("comment"),
            addressDetails = json.optStringOrEmpty("addressDetails"),
            traits = json.getJSONArray("petTraits").toStringList().map { parseWireEnum<PetTrait>(it) },
            features = json.optStringOrEmpty("petFeatures"),
            petPhotoUri = if (hasPhoto) "${api.baseUrl}/pets/$petId/photo?v=$photoVersion" else null,
            location = if (lat != null && lon != null) GeoPoint(lat, lon) else null,
            status = parseWireEnum<RequestStatus>(json.getString("status")),
            chosenVolunteerId = chosenId,
            ownerName = json.optStringOrEmpty("ownerName"),
            ownerPhone = json.optStringOrEmpty("ownerPhone"),
            format = parseWireEnum<CareFormat>(json.getString("format")),
            visitsPerDay = json.optInt("visitsPerDay", 2),
            traitsOther = json.optStringOrEmpty("petTraitsOther"),
            ownerConfirmedCompletion = json.optBoolean("ownerConfirmedCompletion", false),
            volunteerConfirmedCompletion = json.optBoolean("volunteerConfirmedCompletion", false),
            chosenVolunteerName = chosenName
        )
    }
}
