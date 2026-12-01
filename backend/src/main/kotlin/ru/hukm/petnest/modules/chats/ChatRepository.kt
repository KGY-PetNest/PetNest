package ru.hukm.petnest.modules.chats

import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.dao.DaoEntityID
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import ru.hukm.petnest.modules.push.PendingSystemPush
import ru.hukm.petnest.modules.requests.RequestsTable
import ru.hukm.petnest.modules.reviews.ReportReason
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.plugins.database.dbQuery

data class PendingAttachment(
    val kind: AttachmentKind,
    val fileName: String,
    val contentType: String,
    val width: Int,
    val height: Int,
    val data: ByteArray,
)

data class StoredAttachmentMeta(
    val id: Long,
    val messageId: Long,
    val kind: AttachmentKind,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
)

data class StoredAttachmentFile(
    val id: Long,
    val chatId: Long,
    val messageId: Long,
    val fileName: String,
    val contentType: String,
    val data: ByteArray,
)

data class ChatSummaryStats(
    val lastMessage: ChatMessageEntity?,
    val unreadCount: Int,
)

object ChatRepository {
    suspend fun findById(chatId: Long): ChatEntity? = dbQuery {
        ChatEntity.findById(chatId)
    }

    suspend fun findByRequestAndVolunteer(requestId: Long, volunteerId: Long): ChatEntity? = dbQuery {
        findTx(requestId, volunteerId)
    }

    suspend fun openChat(
        requestId: Long,
        ownerId: Long,
        volunteerId: Long,
        viewerId: Long,
    ): ChatEntity = try {
        dbQuery {
            openOrUnhideTx(requestId, ownerId, volunteerId, viewerId)
        }
    } catch (e: ExposedSQLException) {
        if (e.sqlState == "23505") {
            dbQuery { openOrUnhideTx(requestId, ownerId, volunteerId, viewerId) }
        } else {
            throw e
        }
    }

    suspend fun findVisibleForUser(userId: Long): List<ChatEntity> = dbQuery {
        ChatEntity.find {
            ((ChatsTable.owner eq userId) and (ChatsTable.ownerHidden eq false)) or
                ((ChatsTable.volunteer eq userId) and (ChatsTable.volunteerHidden eq false))
        }.toList()
    }

    suspend fun messagesVisibleAfter(
        chatId: Long,
        minExclusiveId: Long,
    ): List<ChatMessageEntity> = dbQuery {
        ChatMessageEntity.find {
            (ChatMessagesTable.chat eq chatId) and (ChatMessagesTable.id greater minExclusiveId)
        }.toList().sortedBy { it.id.value }
    }

    suspend fun summariesForUser(
        chats: List<ChatEntity>,
        viewerId: Long,
    ): Map<Long, ChatSummaryStats> = dbQuery {
        if (chats.isEmpty()) return@dbQuery emptyMap()
        val chatById = chats.associateBy { it.id.value }
        val messages = ChatMessageEntity.find {
            ChatMessagesTable.chat inList chatById.keys
        }.toList().sortedBy { it.id.value }
        val byChat = messages.groupBy { it.chat.value }
        chatById.mapValues { (chatId, chat) ->
            val isOwner = chat.owner.value == viewerId
            val clearedAfter = if (isOwner) chat.ownerClearedAfterMsgId else chat.volunteerClearedAfterMsgId
            val lastRead = if (isOwner) chat.ownerLastReadMsgId else chat.volunteerLastReadMsgId
            val threshold = maxOf(clearedAfter, lastRead)
            val list = byChat[chatId].orEmpty()
            val lastVisible = list.lastOrNull { it.id.value > clearedAfter }
            val unread = list.count { msg ->
                msg.id.value > threshold && msg.sender?.value != viewerId
            }
            ChatSummaryStats(lastVisible, unread)
        }
    }

    suspend fun attachmentsByMessageIds(messageIds: Collection<Long>): Map<Long, StoredAttachmentMeta> = dbQuery {
        val unique = messageIds.distinct()
        if (unique.isEmpty()) return@dbQuery emptyMap()
        ChatAttachmentsTable.select(
            ChatAttachmentsTable.id,
            ChatAttachmentsTable.message,
            ChatAttachmentsTable.kind,
            ChatAttachmentsTable.fileName,
            ChatAttachmentsTable.contentType,
            ChatAttachmentsTable.sizeBytes,
            ChatAttachmentsTable.width,
            ChatAttachmentsTable.height,
        ).where { ChatAttachmentsTable.message inList unique }
            .associate { row ->
                val meta = StoredAttachmentMeta(
                    id = row[ChatAttachmentsTable.id].value,
                    messageId = row[ChatAttachmentsTable.message].value,
                    kind = row[ChatAttachmentsTable.kind],
                    fileName = row[ChatAttachmentsTable.fileName],
                    contentType = row[ChatAttachmentsTable.contentType],
                    sizeBytes = row[ChatAttachmentsTable.sizeBytes],
                    width = row[ChatAttachmentsTable.width],
                    height = row[ChatAttachmentsTable.height],
                )
                meta.messageId to meta
            }
    }

    suspend fun findAttachment(chatId: Long, attachmentId: Long): StoredAttachmentFile? = dbQuery {
        ChatAttachmentsTable.selectAll()
            .where {
                (ChatAttachmentsTable.id eq attachmentId) and (ChatAttachmentsTable.chat eq chatId)
            }.singleOrNull()?.let { row ->
                StoredAttachmentFile(
                    id = row[ChatAttachmentsTable.id].value,
                    chatId = row[ChatAttachmentsTable.chat].value,
                    messageId = row[ChatAttachmentsTable.message].value,
                    fileName = row[ChatAttachmentsTable.fileName],
                    contentType = row[ChatAttachmentsTable.contentType],
                    data = row[ChatAttachmentsTable.data],
                )
            }
    }

    suspend fun addMessage(
        chatId: Long,
        senderId: Long,
        senderRole: UserRole,
        text: String,
        attachment: PendingAttachment?,
    ): Pair<ChatMessageEntity, StoredAttachmentMeta?> = dbQuery {
        val chat = ChatEntity.findById(chatId) ?: throw IllegalStateException("Чат не найден")
        appendMessageTx(
            chat = chat,
            senderId = senderId,
            senderRole = senderRole,
            text = text,
            event = null,
            attachment = attachment,
        )
    }

    suspend fun markRead(chatId: Long, userId: Long): List<Long> = dbQuery {
        val chat = ChatEntity.findById(chatId) ?: return@dbQuery emptyList()
        val latestId = latestMessageIdTx(chatId)
        val isOwner = chat.owner.value == userId
        val changed = if (isOwner) {
            if (latestId > chat.ownerLastReadMsgId) {
                chat.ownerLastReadMsgId = latestId
                true
            } else {
                false
            }
        } else {
            if (latestId > chat.volunteerLastReadMsgId) {
                chat.volunteerLastReadMsgId = latestId
                true
            } else {
                false
            }
        }
        if (changed) listOf(chat.owner.value, chat.volunteer.value) else emptyList()
    }

    suspend fun setBlocked(chatId: Long, userId: Long, blocked: Boolean): Boolean = dbQuery {
        val chat = ChatEntity.findById(chatId) ?: return@dbQuery false
        if (chat.owner.value == userId) {
            chat.ownerBlocked = blocked
        } else {
            chat.volunteerBlocked = blocked
        }
        true
    }

    suspend fun softDelete(chatId: Long, userId: Long): Boolean = dbQuery {
        val chat = ChatEntity.findById(chatId) ?: return@dbQuery false
        val latestId = latestMessageIdTx(chatId)
        if (chat.owner.value == userId) {
            chat.ownerHidden = true
            chat.ownerClearedAfterMsgId = maxOf(chat.ownerClearedAfterMsgId, latestId)
            chat.ownerLastReadMsgId = maxOf(chat.ownerLastReadMsgId, latestId)
        } else {
            chat.volunteerHidden = true
            chat.volunteerClearedAfterMsgId = maxOf(chat.volunteerClearedAfterMsgId, latestId)
            chat.volunteerLastReadMsgId = maxOf(chat.volunteerLastReadMsgId, latestId)
        }
        true
    }

    suspend fun upsertReport(
        chatId: Long,
        reporterId: Long,
        reason: ReportReason,
        comment: String,
    ) = dbQuery {
        val existing = !ChatReportsTable.selectAll()
            .where { (ChatReportsTable.chat eq chatId) and (ChatReportsTable.reporter eq reporterId) }
            .empty()
        if (existing) {
            ChatReportsTable.update({
                (ChatReportsTable.chat eq chatId) and (ChatReportsTable.reporter eq reporterId)
            }) { row ->
                row[ChatReportsTable.reason] = reason
                row[ChatReportsTable.comment] = comment
                row[createdAt] = System.currentTimeMillis()
            }
        } else {
            ChatReportsTable.insert { row ->
                row[chat] = chatId
                row[reporter] = reporterId
                row[ChatReportsTable.reason] = reason
                row[ChatReportsTable.comment] = comment
                row[createdAt] = System.currentTimeMillis()
            }
        }
    }

    fun postSystemEventTx(
        requestId: Long,
        ownerId: Long,
        volunteerId: Long,
        actorUserId: Long?,
        actorRole: UserRole,
        event: ChatEvent,
        createIfMissing: Boolean,
        notifyUsers: MutableSet<Long>,
        pendingPushes: MutableList<PendingSystemPush> = mutableListOf(),
    ) {
        val chat = if (createIfMissing) {
            openOrUnhideTx(requestId, ownerId, volunteerId, forUserId = null)
        } else {
            findTx(requestId, volunteerId)
        } ?: return
        appendMessageTx(
            chat = chat,
            senderId = actorUserId,
            senderRole = actorRole,
            text = "",
            event = event,
            attachment = null,
        )
        notifyUsers.add(ownerId)
        notifyUsers.add(volunteerId)
        pendingPushes.add(
            PendingSystemPush(
                chatId = chat.id.value,
                ownerId = ownerId,
                volunteerId = volunteerId,
                actorUserId = actorUserId,
                event = event,
            )
        )
    }

    fun deleteByRequestTx(requestId: Long, notifyUsers: MutableSet<Long>) {
        val chats = ChatEntity.find { ChatsTable.request eq requestId }.toList()
        if (chats.isEmpty()) return
        val chatIds = chats.map { it.id.value }
        chats.forEach {
            notifyUsers.add(it.owner.value)
            notifyUsers.add(it.volunteer.value)
        }
        ChatReportsTable.deleteWhere { ChatReportsTable.chat inList chatIds }
        ChatAttachmentsTable.deleteWhere { ChatAttachmentsTable.chat inList chatIds }
        ChatMessagesTable.deleteWhere { ChatMessagesTable.chat inList chatIds }
        ChatsTable.deleteWhere { ChatsTable.id inList chatIds }
    }

    private fun findTx(requestId: Long, volunteerId: Long): ChatEntity? =
        ChatEntity.find {
            (ChatsTable.request eq requestId) and (ChatsTable.volunteer eq volunteerId)
        }.singleOrNull()

    private fun openOrUnhideTx(
        requestId: Long,
        ownerId: Long,
        volunteerId: Long,
        forUserId: Long?,
    ): ChatEntity {
        val existing = findTx(requestId, volunteerId)
        if (existing != null) {
            if (forUserId == ownerId && existing.ownerHidden) {
                existing.ownerHidden = false
            } else if (forUserId == volunteerId && existing.volunteerHidden) {
                existing.volunteerHidden = false
            }
            return existing
        }
        return ChatEntity.new {
            this.request = DaoEntityID(requestId, RequestsTable)
            this.owner = DaoEntityID(ownerId, UsersTable)
            this.volunteer = DaoEntityID(volunteerId, UsersTable)
            this.createdAt = System.currentTimeMillis()
        }
    }

    private fun appendMessageTx(
        chat: ChatEntity,
        senderId: Long?,
        senderRole: UserRole,
        text: String,
        event: ChatEvent?,
        attachment: PendingAttachment?,
    ): Pair<ChatMessageEntity, StoredAttachmentMeta?> {
        val now = System.currentTimeMillis()
        val msg = ChatMessageEntity.new {
            this.chat = chat.id
            this.sender = senderId?.let { DaoEntityID(it, UsersTable) }
            this.senderRole = senderRole
            this.text = text
            this.sentAtMs = now
            this.event = event
        }
        val meta = attachment?.let { pending ->
            val attachmentId = ChatAttachmentsTable.insertAndGetId { row ->
                row[this.chat] = chat.id.value
                row[message] = msg.id.value
                row[kind] = pending.kind
                row[fileName] = pending.fileName
                row[contentType] = pending.contentType
                row[sizeBytes] = pending.data.size.toLong()
                row[width] = pending.width
                row[height] = pending.height
                row[data] = pending.data
            }.value
            StoredAttachmentMeta(
                id = attachmentId,
                messageId = msg.id.value,
                kind = pending.kind,
                fileName = pending.fileName,
                contentType = pending.contentType,
                sizeBytes = pending.data.size.toLong(),
                width = pending.width,
                height = pending.height,
            )
        }
        chat.ownerHidden = false
        chat.volunteerHidden = false
        val msgId = msg.id.value
        if (senderId == chat.owner.value && msgId > chat.ownerLastReadMsgId) {
            chat.ownerLastReadMsgId = msgId
        } else if (senderId == chat.volunteer.value && msgId > chat.volunteerLastReadMsgId) {
            chat.volunteerLastReadMsgId = msgId
        }
        return msg to meta
    }

    private fun latestMessageIdTx(chatId: Long): Long =
        ChatMessagesTable.select(ChatMessagesTable.id)
            .where { ChatMessagesTable.chat eq chatId }
            .orderBy(ChatMessagesTable.id, SortOrder.DESC)
            .limit(1)
            .firstOrNull()
            ?.get(ChatMessagesTable.id)
            ?.value ?: 0L
}
