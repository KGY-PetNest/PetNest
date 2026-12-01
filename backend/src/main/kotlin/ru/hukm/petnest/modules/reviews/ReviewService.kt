package ru.hukm.petnest.modules.reviews

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import ru.hukm.petnest.modules.requests.RequestRepository
import ru.hukm.petnest.modules.requests.RequestStatus
import ru.hukm.petnest.modules.users.User
import ru.hukm.petnest.modules.users.UserRepository
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.plugins.statuspages.ConflictException
import ru.hukm.petnest.plugins.statuspages.ForbiddenException
import ru.hukm.petnest.plugins.statuspages.NotFoundException
import ru.hukm.petnest.plugins.statuspages.UnauthorizedException
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.requireValid

@Serializable
data class ReviewCreateRequest(
    val requestId: Long,
    val rating: Int,
    val text: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        val cleanText = text.trim()
        if (rating !in 1..5) add("Оценка должна быть от 1 до 5")
        if (cleanText.length < TEXT_MIN || cleanText.length > TEXT_MAX) {
            add("Текст отзыва — от $TEXT_MIN до $TEXT_MAX символов")
        }
    }

    companion object {
        private const val TEXT_MIN = 10
        private const val TEXT_MAX = 1000
    }
}

@Serializable
data class ReviewReportRequest(
    val reason: ReportReason,
    val comment: String = "",
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        val cleanComment = comment.trim()
        if (reason == ReportReason.OTHER && cleanComment.length < COMMENT_MIN) {
            add("Опишите причину жалобы (от $COMMENT_MIN символов)")
        }
        if (cleanComment.length > COMMENT_MAX) {
            add("Комментарий — до $COMMENT_MAX символов")
        }
    }

    companion object {
        private const val COMMENT_MIN = 10
        private const val COMMENT_MAX = 1000
    }
}

@Serializable
data class OwnerProfileResponse(
    val id: Long,
    val name: String,
    val joinedAt: LocalDate,
    val completedCount: Int,
    val hasAvatar: Boolean = false,
    val avatarVersion: Long = 0,
)

@Serializable
data class ReviewResponse(
    val id: Long,
    val volunteerId: Long,
    val requestId: Long,
    val authorId: Long,
    val authorName: String,
    val volunteerName: String,
    val rating: Int,
    val text: String,
    val date: LocalDate,
    val authorJoinedAt: LocalDate? = null,
    val authorCompletedCount: Int = 0,
    val authorHasAvatar: Boolean = false,
    val authorAvatarVersion: Long = 0,
)

object ReviewService {
    suspend fun create(ownerId: Long, dto: ReviewCreateRequest): ReviewResponse {
        val request = RequestRepository.findById(dto.requestId) ?: throw NotFoundException("Заявка не найдена")
        if (request.ownerId.value != ownerId) throw NotFoundException("Заявка не найдена")
        val volunteerId = request.chosenVolunteerId?.value
        if (request.status != RequestStatus.COMPLETED || volunteerId == null) {
            throw ConflictException("Отзыв можно оставить только после завершения передержки", "REQUEST_NOT_COMPLETED")
        }
        if (ReviewRepository.existsForRequest(dto.requestId)) {
            throw ConflictException("Отзыв по этой заявке уже оставлен", "REVIEW_EXISTS")
        }
        val review = ReviewRepository.create(
            requestId = dto.requestId,
            authorId = ownerId,
            volunteerId = volunteerId,
            rating = dto.rating,
            text = dto.text.trim(),
        )
        return mapMany(listOf(review)).single()
    }

    suspend fun listMine(userId: Long): List<ReviewResponse> {
        val user = UserRepository.findById(userId) ?: throw UnauthorizedException("Требуется авторизация")
        val reviews = when (user.role) {
            UserRole.OWNER -> ReviewRepository.findByAuthor(userId)
            UserRole.VOLUNTEER -> ReviewRepository.findByVolunteer(userId)
        }
        return mapMany(reviews)
    }

    suspend fun listByVolunteer(volunteerId: Long): List<ReviewResponse> {
        val user = UserRepository.findById(volunteerId) ?: throw NotFoundException("Волонтёр не найден")
        if (user.role != UserRole.VOLUNTEER) throw NotFoundException("Волонтёр не найден")
        return mapMany(ReviewRepository.findByVolunteer(volunteerId))
    }

    suspend fun listByOwner(ownerId: Long): List<ReviewResponse> {
        val user = UserRepository.findById(ownerId) ?: throw NotFoundException("Владелец не найден")
        if (user.role != UserRole.OWNER) throw NotFoundException("Владелец не найден")
        return mapMany(ReviewRepository.findByAuthor(ownerId))
    }

    suspend fun getOwnerProfile(ownerId: Long): OwnerProfileResponse {
        val user = UserRepository.findById(ownerId) ?: throw NotFoundException("Владелец не найден")
        if (user.role != UserRole.OWNER) throw NotFoundException("Владелец не найден")
        val completed = ReviewRepository.completedCountsOfOwners(listOf(ownerId))[ownerId] ?: 0
        return OwnerProfileResponse(
            id = user.id.value,
            name = user.fullName,
            joinedAt = user.createdAt,
            completedCount = completed,
            hasAvatar = user.avatar != null,
            avatarVersion = user.avatarVersion,
        )
    }

    suspend fun report(reporterId: Long, reviewId: Long, dto: ReviewReportRequest) {
        val review = ReviewRepository.findById(reviewId) ?: throw NotFoundException("Отзыв не найден")
        if (review.author.value == reporterId) {
            throw ForbiddenException("Нельзя пожаловаться на собственный отзыв")
        }
        ReviewRepository.upsertReport(reviewId, reporterId, dto.reason, dto.comment.trim())
    }

    private suspend fun mapMany(reviews: List<Review>): List<ReviewResponse> {
        if (reviews.isEmpty()) return emptyList()
        val authorIds = reviews.map { it.author.value }.distinct()
        val volunteerIds = reviews.map { it.volunteer.value }.distinct()
        val users = UserRepository.findByIds(authorIds + volunteerIds)
        val completedByOwner = ReviewRepository.completedCountsOfOwners(authorIds)
        return reviews.map { review ->
            val authorId = review.author.value
            val volunteerId = review.volunteer.value
            val author = users[authorId]
            val volunteer = users[volunteerId]
            ReviewResponse(
                id = review.id.value,
                volunteerId = volunteerId,
                requestId = review.request.value,
                authorId = authorId,
                authorName = author?.let { shortPersonName(it.fullName) }.orEmpty(),
                volunteerName = volunteer?.let { shortPersonName(it.fullName) }.orEmpty(),
                rating = review.rating,
                text = review.text,
                date = review.createdAt,
                authorJoinedAt = author?.createdAt,
                authorCompletedCount = completedByOwner[authorId] ?: 0,
                authorHasAvatar = author?.avatar != null,
                authorAvatarVersion = author?.avatarVersion ?: 0,
            )
        }
    }

    private fun shortPersonName(fullName: String): String {
        val words = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (words.size >= 2) "${words[1]} ${words[0].first()}." else fullName.trim()
    }
}
