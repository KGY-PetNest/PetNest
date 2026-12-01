package ru.hukm.petnest.modules.reviews

import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.dao.DaoEntityID
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import ru.hukm.petnest.modules.requests.Request
import ru.hukm.petnest.modules.requests.RequestStatus
import ru.hukm.petnest.modules.requests.RequestsTable
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.plugins.database.dbQuery
import ru.hukm.petnest.plugins.statuspages.ConflictException

object ReviewRepository {
    suspend fun create(
        requestId: Long,
        authorId: Long,
        volunteerId: Long,
        rating: Int,
        text: String,
    ): Review = try {
        dbQuery {
            Review.new {
                this.request = DaoEntityID(requestId, RequestsTable)
                this.author = DaoEntityID(authorId, UsersTable)
                this.volunteer = DaoEntityID(volunteerId, UsersTable)
                this.rating = rating
                this.text = text
                this.createdAt = LocalDate.parse(java.time.LocalDate.now().toString())
            }
        }
    } catch (e: ExposedSQLException) {
        if (e.sqlState == "23505") {
            throw ConflictException("Отзыв по этой заявке уже оставлен", "REVIEW_EXISTS")
        }
        throw e
    }

    suspend fun findById(id: Long): Review? = dbQuery { Review.findById(id) }

    suspend fun existsForRequest(requestId: Long): Boolean = dbQuery {
        !Review.find { ReviewsTable.request eq requestId }.empty()
    }

    suspend fun findByVolunteer(volunteerId: Long): List<Review> = dbQuery {
        Review.find { ReviewsTable.volunteer eq volunteerId }
            .toList()
            .sortedByDescending { it.id.value }
    }

    suspend fun findByAuthor(authorId: Long): List<Review> = dbQuery {
        Review.find { ReviewsTable.author eq authorId }
            .toList()
            .sortedByDescending { it.id.value }
    }

    suspend fun upsertReport(
        reviewId: Long,
        reporterId: Long,
        reason: ReportReason,
        comment: String,
    ) = dbQuery {
        val exists = !ReviewReportsTable.selectAll()
            .where((ReviewReportsTable.review eq reviewId) and (ReviewReportsTable.reporter eq reporterId))
            .empty()
        if (!exists) {
            ReviewReportsTable.insert { row ->
                row[review] = reviewId
                row[reporter] = reporterId
                row[ReviewReportsTable.reason] = reason
                row[ReviewReportsTable.comment] = comment
                row[createdAt] = System.currentTimeMillis()
            }
        }
    }

    suspend fun completedCountsOfOwners(ownerIds: Collection<Long>): Map<Long, Int> = dbQuery {
        val uniqueIds = ownerIds.distinct()
        if (uniqueIds.isEmpty()) return@dbQuery emptyMap()
        Request.find {
            (RequestsTable.ownerId inList uniqueIds) and (RequestsTable.status eq RequestStatus.COMPLETED)
        }.groupingBy { it.ownerId.value }.eachCount()
    }
}
