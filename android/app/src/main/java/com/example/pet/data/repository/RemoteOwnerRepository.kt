package com.example.pet.data.repository

import com.example.pet.data.OwnerProfile
import com.example.pet.data.RequestStatus
import com.example.pet.data.UserProfile
import com.example.pet.data.UserRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate

class RemoteOwnerRepository(
    private val api: ApiClient,
    private val profiles: ProfileRepository,
    private val requests: RequestRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : OwnerRepository {
    private val lock = Any()
    private val remoteCache = LinkedHashMap<String, OwnerProfile>()
    private val state = MutableStateFlow<List<OwnerProfile>>(emptyList())

    @Volatile
    private var currentId: String = ""

    override val currentOwnerId: String
        get() = currentId

    override val owners: StateFlow<List<OwnerProfile>> = state.asStateFlow()

    init {
        scope.launch {
            profiles.profile(UserRole.Owner).collect { publish() }
        }
        scope.launch {
            requests.ownerRequests.collect { publish() }
        }
    }

    override suspend fun loadOwner(ownerId: String): Result<OwnerProfile> = runNetworkCall {
        val response = api.send("GET", "/owners/$ownerId")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        val parsed = parseOwner(JSONObject(response.body))
        upsertAll(listOf(parsed))
        parsed
    }

    fun setCurrentOwner(id: String) {
        currentId = id
        publish()
    }

    fun clearCurrentOwner() {
        currentId = ""
        publish()
    }

    fun upsertAll(list: List<OwnerProfile>) {
        if (list.isEmpty()) return
        synchronized(lock) {
            list.forEach { owner -> remoteCache[owner.id] = owner }
        }
        publish()
    }

    fun reset() {
        currentId = ""
        synchronized(lock) {
            remoteCache.clear()
        }
        state.value = emptyList()
    }

    private fun publish() {
        val ownId = currentId
        val own = if (ownId.isNotBlank()) {
            buildOwnProfile(
                ownId,
                profiles.profile(UserRole.Owner).value,
                requests.ownerRequests.value.count { it.status == RequestStatus.Completed }
            )
        } else {
            null
        }
        val cached = synchronized(lock) {
            remoteCache.values.filter { it.id != ownId }
        }
        state.value = listOfNotNull(own) + cached
    }

    private fun buildOwnProfile(id: String, profile: UserProfile, completedCount: Int) = OwnerProfile(
        id = id,
        name = profile.name,
        avatarUri = profile.avatarUri,
        joinedAt = profile.joinedAt,
        completedCount = completedCount
    )

    private fun parseOwner(json: JSONObject): OwnerProfile {
        val id = json.getLong("id").toString()
        val joined = json.optStringOrEmpty("joinedAt")
            .takeIf { it.isNotBlank() }
            ?.let(LocalDate::parse)
            ?: LocalDate.now()
        val hasAvatar = json.optBoolean("hasAvatar", false)
        val avatarVersion = json.optLong("avatarVersion", if (hasAvatar) 1L else 0L)
        val avatarUri = if (hasAvatar) "${api.baseUrl}/users/$id/avatar?v=$avatarVersion" else null
        return OwnerProfile(
            id = id,
            name = json.getString("name"),
            avatarUri = avatarUri,
            joinedAt = joined,
            completedCount = json.optInt("completedCount", 0)
        )
    }
}
