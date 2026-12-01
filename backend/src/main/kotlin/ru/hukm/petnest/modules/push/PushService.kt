package ru.hukm.petnest.modules.push

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.hukm.petnest.modules.chats.AttachmentKind
import ru.hukm.petnest.modules.chats.ChatEvent
import ru.hukm.petnest.modules.chats.ChatRepository
import ru.hukm.petnest.modules.chats.StoredAttachmentMeta
import ru.hukm.petnest.modules.users.UserRepository
import ru.hukm.petnest.modules.users.UserRole

data class PendingSystemPush(
    val chatId: Long,
    val ownerId: Long,
    val volunteerId: Long,
    val actorUserId: Long?,
    val event: ChatEvent,
)

object PushService {
    private val pushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun configure(credentialsPath: String?) {
        FcmClient.configure(credentialsPath)
    }

    suspend fun registerToken(userId: Long, dto: PushTokenRequest) {
        PushRepository.upsert(userId, dto.token)
    }

    suspend fun unregister(userId: Long, token: String?) {
        PushRepository.delete(userId, token)
    }

    fun notifyChatMessage(
        chatId: Long,
        recipientUserId: Long,
        senderUserId: Long,
        text: String,
        attachment: StoredAttachmentMeta?,
    ) {
        pushScope.launch {
            val users = UserRepository.findByIds(listOf(recipientUserId, senderUserId))
            val recipient = users[recipientUserId] ?: return@launch
            val sender = users[senderUserId] ?: return@launch
            val body = text.trim().ifBlank {
                when (attachment?.kind) {
                    AttachmentKind.IMAGE -> "Фото"
                    AttachmentKind.PDF -> attachment.fileName
                    null -> ""
                }
            }
            if (body.isBlank()) return@launch
            sendToUser(
                userId = recipientUserId,
                role = recipient.role,
                chatId = chatId,
                title = shortPersonName(sender.fullName),
                body = body,
            )
        }
    }

    fun notifyChatEvent(event: PendingSystemPush) {
        pushScope.launch {
            val chat = ChatRepository.findById(event.chatId) ?: return@launch
            val users = UserRepository.findByIds(listOf(event.ownerId, event.volunteerId))
            val owner = users[event.ownerId] ?: return@launch
            val volunteer = users[event.volunteerId] ?: return@launch
            when (event.actorUserId) {
                event.ownerId -> if (!chat.volunteerBlocked) {
                    sendToUser(
                        userId = event.volunteerId,
                        role = UserRole.VOLUNTEER,
                        chatId = event.chatId,
                        title = shortPersonName(owner.fullName),
                        body = eventLabel(event.event, UserRole.VOLUNTEER),
                    )
                }
                event.volunteerId -> if (!chat.ownerBlocked) {
                    sendToUser(
                        userId = event.ownerId,
                        role = UserRole.OWNER,
                        chatId = event.chatId,
                        title = shortPersonName(volunteer.fullName),
                        body = eventLabel(event.event, UserRole.OWNER),
                    )
                }
                else -> {
                    if (!chat.ownerBlocked) {
                        sendToUser(
                            userId = event.ownerId,
                            role = UserRole.OWNER,
                            chatId = event.chatId,
                            title = shortPersonName(volunteer.fullName),
                            body = eventLabel(event.event, UserRole.OWNER),
                        )
                    }
                    if (!chat.volunteerBlocked) {
                        sendToUser(
                            userId = event.volunteerId,
                            role = UserRole.VOLUNTEER,
                            chatId = event.chatId,
                            title = shortPersonName(owner.fullName),
                            body = eventLabel(event.event, UserRole.VOLUNTEER),
                        )
                    }
                }
            }
        }
    }

    private suspend fun sendToUser(
        userId: Long,
        role: UserRole,
        chatId: Long,
        title: String,
        body: String,
    ) {
        val tokens = PushRepository.tokensForUsers(listOf(userId))[userId].orEmpty()
        if (tokens.isEmpty()) return
        val data = mapOf(
            "type" to "chat_message",
            "chatId" to chatId.toString(),
            "role" to role.name,
            "title" to title,
            "body" to body,
        )
        tokens.forEach { token ->
            if (FcmClient.sendDataMessage(token, data) == FcmSendResult.UNREGISTERED) {
                PushRepository.deleteByToken(token)
            }
        }
    }

    private fun eventLabel(event: ChatEvent, role: UserRole): String = when (event) {
        ChatEvent.VOLUNTEER_CHOSEN -> if (role == UserRole.OWNER) {
            "Вы выбрали волонтёра для передержки"
        } else {
            "Владелец выбрал вас для передержки. Точный адрес и телефон теперь в заявке"
        }
        ChatEvent.CHOICE_CANCELLED -> if (role == UserRole.OWNER) {
            "Вы отменили выбор волонтёра"
        } else {
            "Владелец отменил выбор"
        }
        ChatEvent.COMPLETED -> "Передержка завершена"
        ChatEvent.VOLUNTEER_WITHDREW -> if (role == UserRole.OWNER) {
            "Волонтёр отказался от передержки. Заявка снова открыта"
        } else {
            "Вы отказались от передержки"
        }
    }

    private fun shortPersonName(fullName: String): String {
        val words = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (words.size >= 2) "${words[1]} ${words[0].first()}." else fullName.trim()
    }
}
