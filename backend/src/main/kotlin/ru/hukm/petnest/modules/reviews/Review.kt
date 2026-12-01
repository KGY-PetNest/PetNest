package ru.hukm.petnest.modules.reviews

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.dao.LongEntity
import org.jetbrains.exposed.v1.dao.LongEntityClass
import org.jetbrains.exposed.v1.datetime.date
import ru.hukm.petnest.modules.requests.RequestsTable
import ru.hukm.petnest.modules.users.UsersTable

@Serializable
enum class ReportReason {
    SPAM,
    RUDE,
    FRAUD,
    INAPPROPRIATE,
    FAKE,
    OTHER
}

object ReviewsTable : LongIdTable("reviews") {
    val request = reference("request_id", RequestsTable).uniqueIndex()
    val author = reference("author_id", UsersTable)
    val volunteer = reference("volunteer_id", UsersTable)
    val rating = integer("rating")
    val text = varchar("text", 1000)
    val createdAt = date("created_at")
}

object ReviewReportsTable : LongIdTable("review_reports") {
    val review = reference("review_id", ReviewsTable)
    val reporter = reference("reporter_id", UsersTable)
    val reason = enumerationByName("reason", 20, ReportReason::class)
    val comment = varchar("comment", 1000).default("")
    val createdAt = long("created_at")

    init {
        uniqueIndex(review, reporter)
    }
}

class Review(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<Review>(ReviewsTable)

    var request by ReviewsTable.request
    var author by ReviewsTable.author
    var volunteer by ReviewsTable.volunteer
    var rating by ReviewsTable.rating
    var text by ReviewsTable.text
    var createdAt by ReviewsTable.createdAt
}
