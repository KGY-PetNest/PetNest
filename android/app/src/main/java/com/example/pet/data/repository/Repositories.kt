package com.example.pet.data.repository

import com.example.pet.data.Account
import com.example.pet.data.Chat
import com.example.pet.data.ChatAttachment
import com.example.pet.data.ChatMessage
import com.example.pet.data.IncomingMessage
import com.example.pet.data.OwnerProfile
import com.example.pet.data.Pet
import com.example.pet.data.PetRequest
import com.example.pet.data.ReportReason
import com.example.pet.data.Review
import com.example.pet.data.SavedLocation
import com.example.pet.data.ThemeMode
import com.example.pet.data.UserProfile
import com.example.pet.data.UserRole
import com.example.pet.data.Volunteer
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

class RequestOverlapException : IllegalStateException()

class PetInUseException : IllegalStateException()

class RequestClosedException : IllegalStateException()

class WrongPasswordException : IllegalArgumentException()

class InvalidCredentialsException : IllegalArgumentException()

class AccountNotFoundException : NoSuchElementException()

class AccountExistsException : IllegalStateException()

data class AuthUser(
    val fullName: String,
    val email: String,
    val phone: String,
    val role: UserRole,
    val id: String = "",
    val joinedAt: LocalDate? = null,
    val avatarUri: String? = null
)

sealed class SessionCheckResult {
    data class Valid(val user: AuthUser) : SessionCheckResult()
    data object Invalid : SessionCheckResult()
    data object Offline : SessionCheckResult()
}

interface AuthRepository {
    val account: StateFlow<Account?>
    val demoLogin: String?
        get() = null
    suspend fun login(email: String, password: String): Result<UserRole>
    suspend fun register(name: String, phone: String, email: String, password: String, role: UserRole): Result<Unit>
    suspend fun confirmCode(code: String): Result<UserRole>
    suspend fun resendCode(): Result<Unit>
    suspend fun verifySession(): SessionCheckResult
    suspend fun updateProfile(fullName: String, phone: String): Result<Unit>
    suspend fun updateAvatar(photoUri: String?): Result<Unit> = Result.success(Unit)
    suspend fun changeEmail(email: String): Result<Unit>
    suspend fun requestPasswordReset(email: String): Result<Unit>
    suspend fun confirmResetCode(code: String): Result<Unit>
    suspend fun resendResetCode(): Result<Unit>
    suspend fun resetPassword(newPassword: String): Result<Unit>
    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit>
    fun signOutLocally(): String?
    suspend fun revokeSession(sessionId: String)
    suspend fun logout()
}

interface ProfileRepository {
    fun profile(role: UserRole): StateFlow<UserProfile>
    suspend fun updateProfile(role: UserRole, profile: UserProfile): Result<Unit>
    fun syncUser(user: AuthUser)
    fun reset()
}

interface PetRepository {
    val pets: StateFlow<List<Pet>>
    suspend fun ensureLoaded(): Result<Unit> = Result.success(Unit)
    suspend fun refresh(): Result<Unit> = Result.success(Unit)
    suspend fun save(pet: Pet): Result<Pet>
    suspend fun delete(petId: String): Result<Unit>
}

interface RequestRepository {
    val ownerRequests: StateFlow<List<PetRequest>>
    val feed: StateFlow<List<PetRequest>>
    val respondedIds: StateFlow<Set<String>>
    val responses: StateFlow<Map<String, List<String>>>
    val favorites: StateFlow<Map<String, Set<String>>>
    suspend fun ensureOwnerLoaded(): Result<Unit> = Result.success(Unit)
    suspend fun refreshOwner(): Result<Unit> = Result.success(Unit)
    suspend fun ensureFeedLoaded(): Result<Unit> = Result.success(Unit)
    suspend fun refreshFeed(): Result<Unit> = Result.success(Unit)
    suspend fun loadResponses(requestId: String): Result<Unit> = Result.success(Unit)
    suspend fun save(request: PetRequest): Result<Unit>
    suspend fun respond(requestId: String): Result<Unit>
    suspend fun cancelResponse(requestId: String): Result<Unit>
    suspend fun withdraw(requestId: String): Result<Unit>
    suspend fun chooseVolunteer(requestId: String, volunteerId: String?): Result<Unit>
    suspend fun confirmCompletion(requestId: String, role: UserRole): Result<Unit>
    suspend fun delete(requestId: String): Result<Unit>
    fun toggleFavorite(requestId: String, volunteerId: String)
}

interface VolunteerRepository {
    val currentVolunteerId: String
    val volunteers: StateFlow<List<Volunteer>>
    suspend fun ensureLoaded(): Result<Unit> = Result.success(Unit)
    suspend fun refreshMe(): Result<Unit> = Result.success(Unit)
    suspend fun loadVolunteer(id: String): Result<Volunteer>
    suspend fun update(volunteer: Volunteer): Result<Unit>
}

interface OwnerRepository {
    val owners: StateFlow<List<OwnerProfile>>
    val currentOwnerId: String
    suspend fun loadOwner(ownerId: String): Result<OwnerProfile>
}

interface ReviewRepository {
    val reviews: StateFlow<List<Review>>
    suspend fun ensureMineLoaded(): Result<Unit> = Result.success(Unit)
    suspend fun refreshMine(): Result<Unit> = Result.success(Unit)
    suspend fun loadForVolunteer(volunteerId: String): Result<Unit> = Result.success(Unit)
    suspend fun loadForOwner(ownerId: String): Result<Unit> = Result.success(Unit)
    suspend fun add(review: Review): Result<Unit>
    suspend fun report(reviewId: String, reason: ReportReason, comment: String): Result<Unit>
}

interface ChatRepository {
    fun chats(role: UserRole): StateFlow<List<Chat>>
    fun messages(chatId: String): StateFlow<List<ChatMessage>>
    suspend fun refresh(): Result<Unit> = Result.success(Unit)
    suspend fun ensureMessagesLoaded(chatId: String): Result<Unit> = Result.success(Unit)
    suspend fun openChat(role: UserRole, requestId: String, volunteerId: String): Result<Chat>
    suspend fun send(
        chatId: String,
        role: UserRole,
        text: String,
        attachment: ChatAttachment? = null
    ): Result<Unit>
    suspend fun resend(chatId: String, messageId: String): Result<Unit>
    suspend fun markRead(chatId: String)
    val incoming: SharedFlow<IncomingMessage>
    suspend fun block(chatId: String): Result<Unit>
    suspend fun unblock(chatId: String): Result<Unit>
    suspend fun report(chatId: String, reason: ReportReason, comment: String): Result<Unit>
    suspend fun delete(chatId: String): Result<Unit>
}

interface PushRepository {
    suspend fun registerToken(token: String): Result<Unit>
    suspend fun unregister(): Result<Unit>
}

interface SettingsRepository {
    val themeMode: StateFlow<ThemeMode>
    fun setThemeMode(mode: ThemeMode)
    val volunteerLocation: StateFlow<SavedLocation?>
    fun setVolunteerLocation(location: SavedLocation)
    val locationPrompted: Boolean
    fun markLocationPrompted()
    val sessionRole: UserRole?
    fun setSessionRole(role: UserRole?)
    val notificationsPrompted: Boolean
    fun markNotificationsPrompted()
    fun guideSeen(role: UserRole): Boolean
    fun markGuideSeen(role: UserRole)
    val onboardingSeen: Boolean
    fun markOnboardingSeen()
    fun clearVolunteerLocation()
}
