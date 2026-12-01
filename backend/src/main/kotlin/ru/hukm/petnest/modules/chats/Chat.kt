package ru.hukm.petnest.modules.chats

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.dao.LongEntity
import org.jetbrains.exposed.v1.dao.LongEntityClass
import ru.hukm.petnest.modules.requests.RequestsTable
import ru.hukm.petnest.modules.reviews.ReportReason
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.requireValid

@Serializable
enum class AttachmentKind {
    IMAGE,
    PDF
}

@Serializable
enum class ChatMessageStatus {
    SENT,
    READ
}

@Serializable
enum class ChatEvent {
    VOLUNTEER_CHOSEN,
    CHOICE_CANCELLED,
    COMPLETED,
    VOLUNTEER_WITHDREW
}

object ChatsTable : LongIdTable("chats") {
    val request = reference("request_id", RequestsTable)
    val owner = reference("owner_id", UsersTable)
    val volunteer = reference("volunteer_id", UsersTable)
    val ownerBlocked = bool("owner_blocked").default(false)
    val volunteerBlocked = bool("volunteer_blocked").default(false)
    val ownerHidden = bool("owner_hidden").default(false)
    val volunteerHidden = bool("volunteer_hidden").default(false)
    val ownerClearedAfterMsgId = long("owner_cleared_after_msg_id").default(0L)
    val volunteerClearedAfterMsgId = long("volunteer_cleared_after_msg_id").default(0L)
    val ownerLastReadMsgId = long("owner_last_read_msg_id").default(0L)
    val volunteerLastReadMsgId = long("volunteer_last_read_msg_id").default(0L)
    val createdAt = long("created_at")

    init {
        uniqueIndex(request, volunteer)
    }
}

object ChatMessagesTable : LongIdTable("chat_messages") {
    val chat = reference("chat_id", ChatsTable)
    val sender = reference("sender_id", UsersTable).nullable()
    val senderRole = enumerationByName("sender_role", 20, UserRole::class)
    val text = varchar("text", 2000).default("")
    val sentAtMs = long("sent_at_ms")
    val event = enumerationByName("event", 30, ChatEvent::class).nullable()
}

object ChatAttachmentsTable : LongIdTable("chat_attachments") {
    val chat = reference("chat_id", ChatsTable)
    val message = reference("message_id", ChatMessagesTable).uniqueIndex()
    val kind = enumerationByName("kind", 20, AttachmentKind::class)
    val fileName = varchar("file_name", 120)
    val contentType = varchar("content_type", 64)
    val sizeBytes = long("size_bytes")
    val width = integer("width").default(0)
    val height = integer("height").default(0)
    val data = binary("data")
}

object ChatReportsTable : LongIdTable("chat_reports") {
    val chat = reference("chat_id", ChatsTable)
    val reporter = reference("reporter_id", UsersTable)
    val reason = enumerationByName("reason", 20, ReportReason::class)
    val comment = varchar("comment", 1000).default("")
    val createdAt = long("created_at")

    init {
        uniqueIndex(chat, reporter)
    }
}

class ChatEntity(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<ChatEntity>(ChatsTable)

    var request by ChatsTable.request
    var owner by ChatsTable.owner
    var volunteer by ChatsTable.volunteer
    var ownerBlocked by ChatsTable.ownerBlocked
    var volunteerBlocked by ChatsTable.volunteerBlocked
    var ownerHidden by ChatsTable.ownerHidden
    var volunteerHidden by ChatsTable.volunteerHidden
    var ownerClearedAfterMsgId by ChatsTable.ownerClearedAfterMsgId
    var volunteerClearedAfterMsgId by ChatsTable.volunteerClearedAfterMsgId
    var ownerLastReadMsgId by ChatsTable.ownerLastReadMsgId
    var volunteerLastReadMsgId by ChatsTable.volunteerLastReadMsgId
    var createdAt by ChatsTable.createdAt
}

class ChatMessageEntity(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<ChatMessageEntity>(ChatMessagesTable)

    var chat by ChatMessagesTable.chat
    var sender by ChatMessagesTable.sender
    var senderRole by ChatMessagesTable.senderRole
    var text by ChatMessagesTable.text
    var sentAtMs by ChatMessagesTable.sentAtMs
    var event by ChatMessagesTable.event
}

@Serializable
data class OpenChatRequest(
    val requestId: Long,
    val volunteerId: Long,
)

@Serializable
data class ChatReportRequest(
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
data class ChatAttachmentResponse(
    val id: Long,
    val kind: AttachmentKind,
    val name: String,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
data class ChatMessageResponse(
    val id: Long,
    val chatId: Long,
    val senderRole: UserRole,
    val text: String,
    val sentAtEpochMs: Long,
    val status: ChatMessageStatus,
    val attachment: ChatAttachmentResponse? = null,
    val event: ChatEvent? = null,
)

@Serializable
data class ChatResponse(
    val id: Long,
    val requestId: Long,
    val volunteerId: Long,
    val companionId: Long,
    val companionName: String,
    val companionHasAvatar: Boolean = false,
    val companionAvatarVersion: Long = 0,
    val companionPhone: String = "",
    val requestTitle: String,
    val requestStart: LocalDate,
    val requestEnd: LocalDate,
    val petId: Long,
    val petHasPhoto: Boolean = false,
    val petPhotoVersion: Long = 0,
    val lastMessage: ChatMessageResponse? = null,
    val unreadCount: Int = 0,
    val blocked: Boolean = false,
    val blockedByCompanion: Boolean = false,
)

@Serializable
data class ChatEventsResponse(
    val token: String,
    val changed: Boolean,
)
