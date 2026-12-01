package com.example.pet.data.repository

import com.example.pet.data.OwnerProfile
import com.example.pet.data.ReportReason
import com.example.pet.data.Review
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class RemoteReviewRepository(
    private val api: ApiClient,
    private val onOwnersLoaded: (List<OwnerProfile>) -> Unit = {}
) : ReviewRepository {
    private val state = MutableStateFlow<List<Review>>(emptyList())
    private val mineMutex = Mutex()

    @Volatile
    private var mineLoaded = false

    override val reviews: StateFlow<List<Review>> = state.asStateFlow()

    override suspend fun ensureMineLoaded(): Result<Unit> {
        if (mineLoaded) return Result.success(Unit)
        return mineMutex.withLock {
            if (mineLoaded) Result.success(Unit) else fetchMine()
        }
    }

    override suspend fun refreshMine(): Result<Unit> = mineMutex.withLock {
        fetchMine()
    }

    override suspend fun loadForVolunteer(volunteerId: String): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/volunteers/$volunteerId/reviews")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        applyReviewList(JSONArray(response.body))
    }

    override suspend fun loadForOwner(ownerId: String): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/owners/$ownerId/reviews")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        applyReviewList(JSONArray(response.body))
    }

    override suspend fun add(review: Review): Result<Unit> = runNetworkCall {
        val requestIdLong = review.requestId?.toLongOrNull()
            ?: throw IllegalArgumentException("Некорректный id заявки")
        val body = JSONObject()
            .put("requestId", requestIdLong)
            .put("rating", review.rating)
            .put("text", review.text)
        val response = api.send("POST", "/reviews", body)
        if (response.code != 201) {
            throw Exception(api.errorText(response))
        }
        val (parsed, owner) = parseEntry(JSONObject(response.body))
        if (owner != null) onOwnersLoaded(listOf(owner))
        mergeReviews(listOf(parsed))
        mineLoaded = true
    }

    override suspend fun report(reviewId: String, reason: ReportReason, comment: String): Result<Unit> =
        runNetworkCall {
            val body = JSONObject()
                .put("reason", reason.toWireName())
                .put("comment", comment)
            val response = api.send("POST", "/reviews/$reviewId/report", body)
            if (response.code !in 200..299) {
                throw Exception(api.errorText(response))
            }
        }

    fun reset() {
        mineLoaded = false
        state.value = emptyList()
    }

    private suspend fun fetchMine(): Result<Unit> = runNetworkCall {
        val response = api.send("GET", "/reviews/mine")
        if (response.code != 200) {
            throw Exception(api.errorText(response))
        }
        applyReviewList(JSONArray(response.body))
        mineLoaded = true
    }

    private fun applyReviewList(array: JSONArray) {
        val reviews = ArrayList<Review>(array.length())
        val owners = HashMap<String, OwnerProfile>()
        for (i in 0 until array.length()) {
            val (review, owner) = parseEntry(array.getJSONObject(i))
            reviews.add(review)
            if (owner != null) {
                owners[owner.id] = owner
            }
        }
        if (owners.isNotEmpty()) {
            onOwnersLoaded(owners.values.toList())
        }
        mergeReviews(reviews)
    }

    private fun mergeReviews(incoming: List<Review>) {
        if (incoming.isEmpty()) return
        val incomingById = incoming.associateBy { it.id }
        state.update { existing ->
            val retained = existing.filter { it.id !in incomingById }
            (incoming + retained).sortedWith(
                compareByDescending<Review> { it.date }
                    .thenByDescending { it.id.toLongOrNull() ?: 0L }
            )
        }
    }

    private fun parseEntry(json: JSONObject): Pair<Review, OwnerProfile?> {
        val authorId = json.getLong("authorId").toString()
        val authorName = json.getString("authorName")
        val review = Review(
            id = json.getLong("id").toString(),
            volunteerId = json.getLong("volunteerId").toString(),
            requestId = json.getLong("requestId").toString(),
            authorName = authorName,
            rating = json.getInt("rating"),
            text = json.getString("text"),
            date = LocalDate.parse(json.getString("date")),
            authorId = authorId,
            volunteerName = json.optStringOrEmpty("volunteerName")
        )
        val joinedRaw = json.optStringOrEmpty("authorJoinedAt")
        val owner = if (authorName.isNotBlank() && joinedRaw.isNotBlank()) {
            val authorHasAvatar = json.optBoolean("authorHasAvatar", false)
            val authorAvatarVersion = json.optLong("authorAvatarVersion", if (authorHasAvatar) 1L else 0L)
            val avatarUri = if (authorHasAvatar) {
                "${api.baseUrl}/users/$authorId/avatar?v=$authorAvatarVersion"
            } else {
                null
            }
            OwnerProfile(
                id = authorId,
                name = authorName,
                avatarUri = avatarUri,
                joinedAt = LocalDate.parse(joinedRaw),
                completedCount = json.optInt("authorCompletedCount", 0)
            )
        } else {
            null
        }
        return review to owner
    }
}
