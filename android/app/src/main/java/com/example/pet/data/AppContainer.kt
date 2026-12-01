package com.example.pet.data

import android.content.Context
import android.net.Uri
import com.example.pet.data.repository.ApiClient
import com.example.pet.data.repository.AttachmentLoader
import com.example.pet.data.repository.AuthRepository
import com.example.pet.data.repository.ChatRepository
import com.example.pet.data.repository.FakePushRepository
import com.example.pet.data.repository.InMemoryProfileRepository
import com.example.pet.data.repository.OwnerRepository
import com.example.pet.data.repository.PetRepository
import com.example.pet.data.repository.PhotoLoader
import com.example.pet.data.repository.PrefsAuthStorage
import com.example.pet.data.repository.PrefsSettingsRepository
import com.example.pet.data.repository.ProfileRepository
import com.example.pet.data.repository.PushRepository
import com.example.pet.data.repository.RemoteAuthRepository
import com.example.pet.data.repository.RemoteChatRepository
import com.example.pet.data.repository.RemoteOwnerRepository
import com.example.pet.data.repository.RemotePetRepository
import com.example.pet.data.repository.RemoteRequestRepository
import com.example.pet.data.repository.RemoteReviewRepository
import com.example.pet.data.repository.RemoteVolunteerRepository
import com.example.pet.data.repository.RequestRepository
import com.example.pet.data.repository.ReviewRepository
import com.example.pet.data.repository.SettingsRepository
import com.example.pet.data.repository.VolunteerRepository
import com.example.pet.notifications.AppForeground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object AppContainer {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var sessionReader: () -> String? = { null }

    @Volatile
    private var photoReader: (String) -> ByteArray? = { null }

    @Volatile
    private var onSessionExpired: () -> Unit = {}

    @Volatile
    private var lastLoadedSession: String? = null

    private val api = ApiClient(
        baseUrl = RemoteAuthRepository.BASE_URL,
        sessionProvider = { sessionReader() }
    )

    val profiles: ProfileRepository = InMemoryProfileRepository()
    private val volunteerStore = RemoteVolunteerRepository(api)
    val volunteers: VolunteerRepository = volunteerStore
    private val requestStore = RemoteRequestRepository(
        api = api,
        scope = appScope,
        onVolunteersLoaded = { list -> volunteerStore.upsertAll(list) },
        onVolunteerCompleted = { volunteerId ->
            appScope.launch {
                when {
                    volunteerId == null -> Unit
                    volunteerId == volunteerStore.currentVolunteerId -> volunteerStore.refreshMe()
                    else -> volunteerStore.loadVolunteer(volunteerId)
                }
            }
        }
    )
    val requests: RequestRepository = requestStore
    private val petStore = RemotePetRepository(
        api = api,
        photoBytesReader = { uri -> photoReader(uri) },
        onPetSynced = { pet -> requestStore.syncPet(pet) }
    )
    val pets: PetRepository = petStore
    private val ownerStore = RemoteOwnerRepository(api, profiles, requests, appScope)
    val owners: OwnerRepository = ownerStore
    private val reviewStore = RemoteReviewRepository(api) { loaded -> ownerStore.upsertAll(loaded) }
    val reviews: ReviewRepository = reviewStore
    private val chatStore = RemoteChatRepository(
        api = api,
        scope = appScope,
        attachmentBytesReader = { uri -> photoReader(uri) },
        isAppForeground = { AppForeground.visible },
        onUnauthorized = { onSessionExpired() }
    )
    val chats: ChatRepository = chatStore
    val push: PushRepository = FakePushRepository()

    lateinit var settings: SettingsRepository
        private set

    lateinit var auth: AuthRepository
        private set

    fun init(context: Context) {
        val appContext = context.applicationContext
        settings = PrefsSettingsRepository(appContext)
        val authStorage = PrefsAuthStorage(appContext)
        sessionReader = { authStorage.sessionId }
        photoReader = { uri ->
            runCatching {
                appContext.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
            }.getOrNull()
        }
        PhotoLoader.configure(api)
        AttachmentLoader.configure(api, appContext)

        val remoteAuth = RemoteAuthRepository(
            storage = authStorage,
            onUserChanged = { user ->
                if (user == null) {
                    lastLoadedSession = null
                    profiles.reset()
                    volunteerStore.reset()
                    petStore.reset()
                    requestStore.resetAll()
                    ownerStore.reset()
                    reviewStore.reset()
                    chatStore.reset()
                    PhotoLoader.clear()
                    AttachmentLoader.clear()
                } else {
                    profiles.syncUser(user)
                    val session = authStorage.sessionId
                    val isNewSession = session != null && session != lastLoadedSession
                    if (user.role == UserRole.Volunteer) {
                        petStore.reset()
                        ownerStore.clearCurrentOwner()
                        volunteerStore.setCurrentVolunteer(
                            user.id,
                            user.fullName,
                            user.phone,
                            user.joinedAt,
                            user.avatarUri
                        )
                        if (isNewSession) {
                            lastLoadedSession = session
                            appScope.launch { volunteerStore.refreshMe() }
                            appScope.launch { requestStore.refreshFeed() }
                            appScope.launch { reviewStore.refreshMine() }
                            chatStore.startSync(user.role)
                        }
                    } else {
                        volunteerStore.reset()
                        ownerStore.setCurrentOwner(user.id)
                        requestStore.syncOwnerMeta(user.fullName, user.phone)
                        if (isNewSession) {
                            lastLoadedSession = session
                            appScope.launch { petStore.refresh() }
                            appScope.launch { requestStore.refreshOwner() }
                            appScope.launch { reviewStore.refreshMine() }
                            chatStore.startSync(user.role)
                        }
                    }
                }
            },
            photoBytesReader = { uri -> photoReader(uri) }
        )
        remoteAuth.cachedUser?.let { cached ->
            profiles.syncUser(cached)
            lastLoadedSession = authStorage.sessionId
            if (cached.role == UserRole.Volunteer) {
                volunteerStore.setCurrentVolunteer(
                    cached.id,
                    cached.fullName,
                    cached.phone,
                    cached.joinedAt,
                    cached.avatarUri
                )
                appScope.launch { volunteerStore.refreshMe() }
                appScope.launch { requestStore.refreshFeed() }
                appScope.launch { reviewStore.refreshMine() }
            } else {
                ownerStore.setCurrentOwner(cached.id)
                appScope.launch { petStore.refresh() }
                appScope.launch { requestStore.refreshOwner() }
                appScope.launch { reviewStore.refreshMine() }
            }
            chatStore.startSync(cached.role)
        }
        onSessionExpired = { remoteAuth.signOutLocally() }
        auth = remoteAuth
    }
}
