package ru.hukm.petnest.modules.chats

import kotlinx.datetime.LocalDate
import ru.hukm.petnest.modules.pets.Pet
import ru.hukm.petnest.modules.pets.PetRepository
import ru.hukm.petnest.modules.push.PushService
import ru.hukm.petnest.modules.requests.Request
import ru.hukm.petnest.modules.requests.RequestRepository
import ru.hukm.petnest.modules.requests.RequestStatus
import ru.hukm.petnest.modules.users.User
import ru.hukm.petnest.modules.users.UserRepository
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.plugins.statuspages.ForbiddenException
import ru.hukm.petnest.plugins.statuspages.NotFoundException
import ru.hukm.petnest.plugins.statuspages.UnauthorizedException
import ru.hukm.petnest.plugins.validation.AttachmentCodec
import ru.hukm.petnest.plugins.validation.ValidationException

data class IncomingAttachmentUpload(
    val requestedKind: AttachmentKind?,
    val fileName: String,
    val width: Int,
    val height: Int,
    val bytes: ByteArray,
)

object ChatService {
    private const val TEXT_MAX = 1000
    private const val FILE_NAME_MAX = 120

    suspend fun list(userId: Long): List<ChatResponse> {
        val rawChats = ChatRepository.findVisibleForUser(userId)
        if (rawChats.isEmpty()) return emptyList()
        val requestIds = rawChats.map { it.request.value }.distinct()
        RequestRepository.finalizeExpiredByIds(requestIds)
        val chats = ChatRepository.findVisibleForUser(userId)
        if (chats.isEmpty()) return emptyList()

        val requests = requestIds.mapNotNull { id -> RequestRepository.findById(id)?.let { id to it } }.toMap()
        val petIds = requests.values.map { it.petId.value }.distinct()
        val pets = PetRepository.findByIds(petIds)
        val companionIds = chats.map { companionId(it, userId) }.distinct()
        val users = UserRepository.findByIds(companionIds + userId)
        val summaries = ChatRepository.summariesForUser(chats, userId)
        val lastMessageIds = summaries.values.mapNotNull { it.lastMessage?.id?.value }
        val attachments = ChatRepository.attachmentsByMessageIds(lastMessageIds)

        return chats.mapNotNull { chat ->
            val req = requests[chat.request.value] ?: return@mapNotNull null
            val pet = pets[req.petId.value] ?: return@mapNotNull null
            val stats = summaries[chat.id.value] ?: ChatSummaryStats(null, 0)
            toChatResponse(
                chat = chat,
                viewerId = userId,
                request = req,
                pet = pet,
                companion = users[companionId(chat, userId)],
                lastMessage = stats.lastMessage,
                lastAttachment = stats.lastMessage?.let { attachments[it.id.value] },
                unreadCount = stats.unreadCount,
            )
        }.sortedByDescending { it.lastMessage?.sentAtEpochMs ?: 0L }
    }

    suspend fun openChat(userId: Long, dto: OpenChatRequest): ChatResponse {
        val caller = UserRepository.findById(userId) ?: throw UnauthorizedException("Требуется авторизация")
        val request = RequestRepository.findById(dto.requestId) ?: throw NotFoundException("Заявка не найдена")
        val volunteerUser = UserRepository.findById(dto.volunteerId)
            ?: throw NotFoundException("Пользователь не найден")

        val existing = ChatRepository.findByRequestAndVolunteer(dto.requestId, dto.volunteerId)
        when (caller.role) {
            UserRole.OWNER -> {
                if (request.ownerId.value != userId) throw NotFoundException("Заявка не найдена")
                if (dto.volunteerId == userId || volunteerUser.role != UserRole.VOLUNTEER) {
                    throw ValidationException(listOf("Некорректный волонтёр"))
                }
                val eligible = existing != null ||
                    request.chosenVolunteerId?.value == dto.volunteerId ||
                    RequestRepository.hasResponse(dto.requestId, dto.volunteerId)
                if (!eligible) throw ForbiddenException("Волонтёр не откликался на заявку")
            }
            UserRole.VOLUNTEER -> {
                if (dto.volunteerId != userId) throw ForbiddenException("Нет доступа к чату")
                if (request.ownerId.value == userId) throw ForbiddenException("Нет доступа к чату")
                val eligible = existing != null ||
                    request.chosenVolunteerId?.value == userId ||
                    RequestRepository.hasResponse(dto.requestId, userId)
                if (!eligible) throw ForbiddenException("Сначала откликнитесь на заявку")
            }
        }

        val chat = ChatRepository.openChat(
            requestId = dto.requestId,
            ownerId = request.ownerId.value,
            volunteerId = dto.volunteerId,
            viewerId = userId,
        )
        ChatEventBus.publish(userId)
        val pet = PetRepository.findById(request.petId.value) ?: throw NotFoundException("Питомец не найден")
        val companion = UserRepository.findById(companionId(chat, userId))
        val stats = ChatRepository.summariesForUser(listOf(chat), userId)[chat.id.value] ?: ChatSummaryStats(null, 0)
        val attachments = stats.lastMessage?.let {
            ChatRepository.attachmentsByMessageIds(listOf(it.id.value))
        }.orEmpty()
        return toChatResponse(
            chat = chat,
            viewerId = userId,
            request = request,
            pet = pet,
            companion = companion,
            lastMessage = stats.lastMessage,
            lastAttachment = stats.lastMessage?.let { attachments[it.id.value] },
            unreadCount = stats.unreadCount,
        )
    }

    suspend fun getMessages(userId: Long, chatId: Long, afterId: Long): List<ChatMessageResponse> {
        val initial = requireParticipantChat(chatId, userId)
        RequestRepository.finalizeExpiredByIds(listOf(initial.request.value))
        val chat = requireParticipantChat(chatId, userId)
        val clearedAfter = clearedAfterFor(chat, userId)
        val threshold = maxOf(clearedAfter, afterId)
        val messages = ChatRepository.messagesVisibleAfter(chatId, threshold)
        if (messages.isEmpty()) return emptyList()
        val attachments = ChatRepository.attachmentsByMessageIds(messages.map { it.id.value })
        val otherLastRead = otherLastReadFor(chat, userId)
        val myLastRead = myLastReadFor(chat, userId)
        return messages.map { msg ->
            toMessageResponse(
                msg = msg,
                viewerId = userId,
                myLastReadMsgId = myLastRead,
                otherLastReadMsgId = otherLastRead,
                attachment = attachments[msg.id.value],
            )
        }
    }

    suspend fun sendMessage(
        userId: Long,
        chatId: Long,
        text: String,
        upload: IncomingAttachmentUpload?,
    ): ChatMessageResponse {
        val chat = requireParticipantChat(chatId, userId)
        val request = RequestRepository.findById(chat.request.value) ?: throw NotFoundException("Заявка не найдена")
        val isOwner = chat.owner.value == userId
        val blockedByMe = if (isOwner) chat.ownerBlocked else chat.volunteerBlocked
        val blockedByOther = if (isOwner) chat.volunteerBlocked else chat.ownerBlocked
        if (blockedByMe) throw ForbiddenException("Вы заблокировали собеседника")
        if (blockedByOther) throw ForbiddenException("Собеседник ограничил переписку")

        if (!isOwner) {
            val today = LocalDate.parse(java.time.LocalDate.now().toString())
            val canVolunteerWrite = request.chosenVolunteerId?.value == userId ||
                (request.status == RequestStatus.OPEN && request.start >= today &&
                    RequestRepository.hasResponse(request.id.value, userId))
            if (!canVolunteerWrite) {
                throw ForbiddenException("Переписка закрыта: вы больше не участвуете в этой заявке")
            }
        }

        val cleanText = text.trim()
        if (cleanText.length > TEXT_MAX) {
            throw ValidationException(listOf("Сообщение слишком длинное (максимум $TEXT_MAX символов)"))
        }
        if (cleanText.isEmpty() && upload == null) {
            throw ValidationException(listOf("Введите сообщение или выберите файл"))
        }

        val pending = upload?.let { file ->
            val (kind, contentType) = AttachmentCodec.validate(file.requestedKind, file.bytes)
            val fallbackName = if (kind == AttachmentKind.PDF) "document.pdf" else "image.jpg"
            val cleanName = file.fileName.trim().take(FILE_NAME_MAX).ifBlank { fallbackName }
            PendingAttachment(
                kind = kind,
                fileName = cleanName,
                contentType = contentType,
                width = file.width.coerceAtLeast(0),
                height = file.height.coerceAtLeast(0),
                data = file.bytes,
            )
        }

        val senderRole = if (isOwner) UserRole.OWNER else UserRole.VOLUNTEER
        val (msg, meta) = ChatRepository.addMessage(chatId, userId, senderRole, cleanText, pending)
        ChatEventBus.publish(chat.owner.value, chat.volunteer.value)
        PushService.notifyChatMessage(
            chatId = chatId,
            recipientUserId = companionId(chat, userId),
            senderUserId = userId,
            text = cleanText,
            attachment = meta,
        )
        val refreshed = requireParticipantChat(chatId, userId)
        return toMessageResponse(
            msg = msg,
            viewerId = userId,
            myLastReadMsgId = myLastReadFor(refreshed, userId),
            otherLastReadMsgId = otherLastReadFor(refreshed, userId),
            attachment = meta,
        )
    }

    suspend fun getAttachment(userId: Long, chatId: Long, attachmentId: Long): StoredAttachmentFile {
        val chat = requireParticipantChat(chatId, userId)
        val file = ChatRepository.findAttachment(chatId, attachmentId)
            ?: throw NotFoundException("Вложение не найдено")
        if (file.messageId <= clearedAfterFor(chat, userId)) {
            throw NotFoundException("Вложение не найдено")
        }
        return file
    }

    suspend fun markRead(userId: Long, chatId: Long) {
        requireParticipantChat(chatId, userId)
        val notifyUsers = ChatRepository.markRead(chatId, userId)
        ChatEventBus.publish(notifyUsers)
    }

    suspend fun setBlocked(userId: Long, chatId: Long, blocked: Boolean) {
        val chat = requireParticipantChat(chatId, userId)
        ChatRepository.setBlocked(chatId, userId, blocked)
        ChatEventBus.publish(chat.owner.value, chat.volunteer.value)
    }

    suspend fun deleteChat(userId: Long, chatId: Long) {
        requireParticipantChat(chatId, userId)
        ChatRepository.softDelete(chatId, userId)
        ChatEventBus.publish(userId)
    }

    suspend fun reportChat(userId: Long, chatId: Long, dto: ChatReportRequest) {
        requireParticipantChat(chatId, userId)
        ChatRepository.upsertReport(chatId, userId, dto.reason, dto.comment.trim())
    }

    private suspend fun requireParticipantChat(chatId: Long, userId: Long): ChatEntity {
        val chat = ChatRepository.findById(chatId) ?: throw NotFoundException("Чат не найден")
        if (chat.owner.value != userId && chat.volunteer.value != userId) {
            throw NotFoundException("Чат не найден")
        }
        return chat
    }

    private fun companionId(chat: ChatEntity, viewerId: Long): Long =
        if (chat.owner.value == viewerId) chat.volunteer.value else chat.owner.value

    private fun clearedAfterFor(chat: ChatEntity, viewerId: Long): Long =
        if (chat.owner.value == viewerId) chat.ownerClearedAfterMsgId else chat.volunteerClearedAfterMsgId

    private fun myLastReadFor(chat: ChatEntity, viewerId: Long): Long =
        if (chat.owner.value == viewerId) chat.ownerLastReadMsgId else chat.volunteerLastReadMsgId

    private fun otherLastReadFor(chat: ChatEntity, viewerId: Long): Long =
        if (chat.owner.value == viewerId) chat.volunteerLastReadMsgId else chat.ownerLastReadMsgId

    private fun toChatResponse(
        chat: ChatEntity,
        viewerId: Long,
        request: Request,
        pet: Pet,
        companion: User?,
        lastMessage: ChatMessageEntity?,
        lastAttachment: StoredAttachmentMeta?,
        unreadCount: Int,
    ): ChatResponse {
        val isOwner = chat.owner.value == viewerId
        val phoneVisible = request.chosenVolunteerId?.value == chat.volunteer.value &&
            request.status != RequestStatus.OPEN
        val myLastRead = myLastReadFor(chat, viewerId)
        val otherLastRead = otherLastReadFor(chat, viewerId)
        return ChatResponse(
            id = chat.id.value,
            requestId = request.id.value,
            volunteerId = chat.volunteer.value,
            companionId = companionId(chat, viewerId),
            companionName = companion?.fullName.orEmpty(),
            companionHasAvatar = companion?.avatar != null,
            companionAvatarVersion = companion?.avatarVersion ?: 0L,
            companionPhone = if (phoneVisible) companion?.phone.orEmpty() else "",
            requestTitle = pet.name,
            requestStart = request.start,
            requestEnd = request.end,
            petId = pet.id.value,
            petHasPhoto = pet.photo != null,
            petPhotoVersion = pet.photoVersion,
            lastMessage = lastMessage?.let {
                toMessageResponse(it, viewerId, myLastRead, otherLastRead, lastAttachment)
            },
            unreadCount = unreadCount,
            blocked = if (isOwner) chat.ownerBlocked else chat.volunteerBlocked,
            blockedByCompanion = if (isOwner) chat.volunteerBlocked else chat.ownerBlocked,
        )
    }

    private fun toMessageResponse(
        msg: ChatMessageEntity,
        viewerId: Long,
        myLastReadMsgId: Long,
        otherLastReadMsgId: Long,
        attachment: StoredAttachmentMeta?,
    ): ChatMessageResponse {
        val isMine = msg.sender?.value == viewerId
        val status = when {
            msg.event != null -> ChatMessageStatus.READ
            isMine -> if (msg.id.value <= otherLastReadMsgId) ChatMessageStatus.READ else ChatMessageStatus.SENT
            else -> if (msg.id.value <= myLastReadMsgId) ChatMessageStatus.READ else ChatMessageStatus.SENT
        }
        return ChatMessageResponse(
            id = msg.id.value,
            chatId = msg.chat.value,
            senderRole = msg.senderRole,
            text = msg.text,
            sentAtEpochMs = msg.sentAtMs,
            status = status,
            attachment = attachment?.let {
                ChatAttachmentResponse(
                    id = it.id,
                    kind = it.kind,
                    name = it.fileName,
                    sizeBytes = it.sizeBytes,
                    width = it.width,
                    height = it.height,
                )
            },
            event = msg.event,
        )
    }
}
