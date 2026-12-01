package com.example.pet.data.repository

import com.example.pet.data.AttachmentKind
import com.example.pet.data.Chat
import com.example.pet.data.ChatAttachment
import com.example.pet.data.ChatEvent
import com.example.pet.data.ChatMessage
import com.example.pet.data.DayMonthFormat
import com.example.pet.data.IncomingMessage
import com.example.pet.data.MessageStatus
import com.example.pet.data.ReportReason
import com.example.pet.data.UserRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

class RemoteChatRepository(
    private val api: ApiClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val attachmentBytesReader: (String) -> ByteArray? = { null },
    private val isAppForeground: () -> Boolean = { true },
    private val onUnauthorized: () -> Unit = {}
) : ChatRepository {
    private val lock = Any()
    private val refreshMutex = Mutex()
    private val chatLocks = HashMap<String, Mutex>()
    private val chatsState = MutableStateFlow<List<Chat>>(emptyList())
    private val emptyChatsState = MutableStateFlow<List<Chat>>(emptyList()).asStateFlow()
    private val messageFlows = HashMap<String, MutableStateFlow<List<ChatMessage>>>()
    private val loadedChats = HashSet<String>()
    private val knownLastMsgIds = HashMap<String, Long>()
    private val incomingFlow = MutableSharedFlow<IncomingMessage>(extraBufferCapacity = INCOMING_BUFFER)

    @Volatile
    private var activeRole: UserRole? = null

    @Volatile
    private var initialSynced = false

    @Volatile
    private var lastEventToken: String? = null

    private var syncJob: Job? = null

    override val incoming: SharedFlow<IncomingMessage> = incomingFlow.asSharedFlow()

    override fun chats(role: UserRole): StateFlow<List<Chat>> =
        if (activeRole == null || activeRole == role) chatsState.asStateFlow() else emptyChatsState

    override fun messages(chatId: String): StateFlow<List<ChatMessage>> = synchronized(lock) {
        messageFlows.getOrPut(chatId) { MutableStateFlow(emptyList()) }.asStateFlow()
    }

    fun setActiveRole(role: UserRole?) {
        activeRole = role
    }

    fun startSync(role: UserRole) {
        activeRole = role
        syncJob?.cancel()
        syncJob = scope.launch {
            refresh()
            var wasPaused = false
            while (isActive) {
                if (!isAppForeground()) {
                    wasPaused = true
                    delay(BACKGROUND_PAUSE_MS)
                    continue
                }
                if (wasPaused) {
                    wasPaused = false
                    refresh()
                }
                try {
                    val query = buildString {
                        append("/chats/events?waitMs=").append(LONG_POLL_WAIT_MS)
                        lastEventToken?.let { token ->
                            append("&afterToken=").append(URLEncoder.encode(token, Charsets.UTF_8.name()))
                        }
                    }
                    val response = api.send("GET", query)
                    when (response.code) {
                        200 -> {
                            val json = JSONObject(response.body)
                            lastEventToken = json.optStringOrEmpty("token").ifBlank { lastEventToken }
                            if (json.optBoolean("changed", false)) {
                                refresh()
                            }
                        }
                        401 -> {
                            onUnauthorized()
                            return@launch
                        }
                        else -> delay(ERROR_RETRY_MS)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    delay(ERROR_RETRY_MS)
                }
            }
        }
    }

    fun reset() {
        syncJob?.cancel()
        syncJob = null
        activeRole = null
        initialSynced = false
        lastEventToken = null
        synchronized(lock) {
            loadedChats.clear()
            knownLastMsgIds.clear()
            chatLocks.clear()
            messageFlows.values.forEach { it.value = emptyList() }
        }
        chatsState.value = emptyList()
    }

    override suspend fun refresh(): Result<Unit> = refreshMutex.withLock {
        runNetworkCall {
            val response = api.send("GET", "/chats")
            when (response.code) {
                200 -> {
                    val array = JSONArray(response.body)
                    val remoteChats = (0 until array.length()).map { parseChat(array.getJSONObject(it)) }
                    applyRemoteChats(remoteChats)
                }
                401 -> {
                    onUnauthorized()
                    throw Exception(api.errorText(response))
                }
                else -> throw Exception(api.errorText(response))
            }
        }
    }

    override suspend fun ensureMessagesLoaded(chatId: String): Result<Unit> =
        chatMutex(chatId).withLock {
            runNetworkCall { fetchMessagesLocked(chatId, onlyNew = false) }
        }

    override suspend fun openChat(role: UserRole, requestId: String, volunteerId: String): Result<Chat> =
        runNetworkCall {
            activeRole = role
            val reqLong = requestId.toLongOrNull() ?: throw IllegalArgumentException("Некорректный id заявки")
            val volLong = volunteerId.toLongOrNull() ?: throw IllegalArgumentException("Некорректный id волонтёра")
            val body = JSONObject().put("requestId", reqLong).put("volunteerId", volLong)
            val response = api.send("POST", "/chats", body)
            if (response.code == 401) onUnauthorized()
            if (response.code !in 200..299) throw Exception(api.errorText(response))
            val opened = parseChat(JSONObject(response.body))
            upsertChat(opened)
            opened
        }

    override suspend fun send(
        chatId: String,
        role: UserRole,
        text: String,
        attachment: ChatAttachment?
    ): Result<Unit> = runNetworkCall {
        activeRole = role
        val body = text.trim()
        if (body.isEmpty() && attachment == null) throw IllegalArgumentException("Пустое сообщение")
        val existingChat = chatsState.value.firstOrNull { it.id == chatId }
        if (existingChat != null && (existingChat.blocked || existingChat.blockedByCompanion)) {
            throw IllegalStateException("Переписка заблокирована")
        }
        val bytes = attachment?.let {
            attachmentBytesReader(it.uri) ?: throw IllegalStateException("Не удалось прочитать файл")
        }
        val localId = "local-${UUID.randomUUID()}"
        val optimistic = ChatMessage(
            id = localId,
            chatId = chatId,
            senderRole = role,
            text = body,
            sentAt = LocalDateTime.now(),
            status = MessageStatus.Sending,
            attachment = attachment
        )
        addOrReplaceMessage(chatId, localId, optimistic)
        performUpload(chatId, localId, optimistic, bytes, throwOnTransient = false)
    }

    override suspend fun resend(chatId: String, messageId: String): Result<Unit> = runNetworkCall {
        val current = messageFlowFor(chatId).value.firstOrNull { it.id == messageId }
            ?: throw NoSuchElementException("Сообщение не найдено")
        val bytes = current.attachment?.let { att ->
            attachmentBytesReader(att.uri) ?: throw IllegalStateException("Не удалось прочитать файл")
        }
        val sending = current.copy(status = MessageStatus.Sending)
        addOrReplaceMessage(chatId, messageId, sending)
        performUpload(chatId, messageId, sending, bytes, throwOnTransient = true)
    }

    override suspend fun markRead(chatId: String) {
        val previous = chatsState.value.firstOrNull { it.id == chatId }
        if (previous != null && previous.unreadCount > 0) {
            upsertChat(previous.copy(unreadCount = 0))
        }
        try {
            val response = api.send("POST", "/chats/$chatId/read")
            if (response.code == 401) onUnauthorized()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    override suspend fun block(chatId: String): Result<Unit> = runNetworkCall {
        val response = api.send("POST", "/chats/$chatId/block")
        if (response.code == 401) onUnauthorized()
        if (response.code !in 200..299) throw Exception(api.errorText(response))
        chatsState.value.firstOrNull { it.id == chatId }?.let { upsertChat(it.copy(blocked = true)) }
    }

    override suspend fun unblock(chatId: String): Result<Unit> = runNetworkCall {
        val response = api.send("DELETE", "/chats/$chatId/block")
        if (response.code == 401) onUnauthorized()
        if (response.code !in 200..299) throw Exception(api.errorText(response))
        chatsState.value.firstOrNull { it.id == chatId }?.let { upsertChat(it.copy(blocked = false)) }
    }

    override suspend fun report(chatId: String, reason: ReportReason, comment: String): Result<Unit> =
        runNetworkCall {
            val body = JSONObject()
                .put("reason", reason.toWireName())
                .put("comment", comment)
            val response = api.send("POST", "/chats/$chatId/report", body)
            if (response.code == 401) onUnauthorized()
            if (response.code !in 200..299) throw Exception(api.errorText(response))
        }

    override suspend fun delete(chatId: String): Result<Unit> = runNetworkCall {
        val response = api.send("DELETE", "/chats/$chatId")
        if (response.code == 401) onUnauthorized()
        if (response.code !in 200..299) throw Exception(api.errorText(response))
        chatsState.update { list -> list.filterNot { it.id == chatId } }
        synchronized(lock) {
            loadedChats.remove(chatId)
            knownLastMsgIds.remove(chatId)
            messageFlows[chatId]?.value = emptyList()
        }
    }

    private suspend fun performUpload(
        chatId: String,
        localId: String,
        optimistic: ChatMessage,
        fileBytes: ByteArray?,
        throwOnTransient: Boolean
    ) {
        val fields = buildMap {
            put("text", optimistic.text)
            optimistic.attachment?.let { att ->
                put("kind", att.kind.toWireName())
                put("width", att.width.toString())
                put("height", att.height.toString())
            }
        }
        val contentType = when (optimistic.attachment?.kind) {
            AttachmentKind.Image -> if (optimistic.attachment.name.endsWith(".png", ignoreCase = true)) {
                "image/png"
            } else {
                "image/jpeg"
            }
            AttachmentKind.Pdf -> "application/pdf"
            null -> null
        }
        val response = try {
            api.sendMultipart(
                path = "/chats/$chatId/messages",
                fields = fields,
                filePartName = if (fileBytes != null) "file" else null,
                fileName = optimistic.attachment?.name,
                contentType = contentType,
                fileBytes = fileBytes
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            addOrReplaceMessage(chatId, localId, optimistic.copy(status = MessageStatus.Failed))
            if (throwOnTransient) throw e
            return
        }

        when (response.code) {
            201, 200 -> {
                val created = parseMessage(JSONObject(response.body))
                addOrReplaceMessage(chatId, localId, created)
                created.id.toLongOrNull()?.let { id ->
                    synchronized(lock) { knownLastMsgIds[chatId] = maxOf(knownLastMsgIds[chatId] ?: 0L, id) }
                }
            }
            401 -> {
                removeMessage(chatId, localId)
                onUnauthorized()
                throw Exception(api.errorText(response))
            }
            400, 403, 404 -> {
                removeMessage(chatId, localId)
                throw Exception(api.errorText(response))
            }
            else -> {
                addOrReplaceMessage(chatId, localId, optimistic.copy(status = MessageStatus.Failed))
                if (throwOnTransient) throw Exception(api.errorText(response))
            }
        }
    }

    private suspend fun applyRemoteChats(remoteChats: List<Chat>) {
        val emitRole = activeRole
        val chatsToReload = ArrayList<String>()
        val notifications = ArrayList<IncomingMessage>()
        val previousChatsById = chatsState.value.associateBy { it.id }

        synchronized(lock) {
            val remoteById = remoteChats.associateBy { it.id }
            remoteChats.forEach { chat ->
                val last = chat.lastMessage
                val lastId = last?.id?.toLongOrNull() ?: 0L
                val prevId = knownLastMsgIds[chat.id] ?: 0L
                val prevStatus = previousChatsById[chat.id]?.lastMessage?.status
                val statusChanged = last != null && prevStatus != null && last.status != prevStatus
                if (lastId > prevId) {
                    knownLastMsgIds[chat.id] = lastId
                    if (chat.id in loadedChats) {
                        chatsToReload.add(chat.id)
                    }
                    if (initialSynced &&
                        emitRole != null &&
                        last != null &&
                        chat.unreadCount > 0 &&
                        (last.event != null || last.senderRole != emitRole)
                    ) {
                        notifications.add(IncomingMessage(emitRole, chat, last))
                    }
                } else if (statusChanged && chat.id in loadedChats) {
                    chatsToReload.add(chat.id)
                }
            }
            loadedChats.retainAll(remoteById.keys)
        }

        val currentMessages = synchronized(lock) {
            messageFlows.mapValues { (_, flow) -> flow.value }
        }
        val mergedChats = remoteChats.map { remote ->
            val pendingLast = currentMessages[remote.id]
                .orEmpty()
                .lastOrNull { it.status == MessageStatus.Sending || it.status == MessageStatus.Failed }
            val chosenLast = if (pendingLast != null &&
                (remote.lastMessage == null || pendingLast.sentAt.isAfter(remote.lastMessage.sentAt))
            ) {
                pendingLast
            } else {
                remote.lastMessage
            }
            remote.copy(lastMessage = chosenLast)
        }.sortedByDescending { it.lastMessage?.sentAt }

        chatsState.value = mergedChats
        initialSynced = true

        notifications.forEach { incomingFlow.tryEmit(it) }
        chatsToReload.forEach { chatId ->
            chatMutex(chatId).withLock {
                runCatching { fetchMessagesLocked(chatId, onlyNew = false) }
            }
        }
    }

    private suspend fun fetchMessagesLocked(chatId: String, onlyNew: Boolean) {
        val current = messageFlowFor(chatId).value
        val maxServerId = if (onlyNew) {
            current.mapNotNull { it.id.toLongOrNull() }.maxOrNull() ?: 0L
        } else {
            0L
        }
        val response = api.send("GET", "/chats/$chatId/messages?afterId=$maxServerId")
        if (response.code == 401) onUnauthorized()
        if (response.code !in 200..299) throw Exception(api.errorText(response))
        val array = JSONArray(response.body)
        val incomingMessages = (0 until array.length()).map { parseMessage(array.getJSONObject(it)) }
        mergeMessages(chatId, incomingMessages, replaceServerMessages = !onlyNew)
        synchronized(lock) { loadedChats.add(chatId) }
    }

    private fun mergeMessages(chatId: String, serverMessages: List<ChatMessage>, replaceServerMessages: Boolean) {
        val flow = messageFlowFor(chatId)
        val serverById = serverMessages.associateBy { it.id }
        val localUnsent = flow.value.filter { it.status == MessageStatus.Sending || it.status == MessageStatus.Failed }
        val retainedServer = if (replaceServerMessages) {
            emptyList()
        } else {
            flow.value.filter { it.id.toLongOrNull() != null && it.id !in serverById }
        }
        val combined = (retainedServer + serverMessages + localUnsent)
            .distinctBy { it.id }
            .sortedWith(compareBy<ChatMessage>({ it.sentAt }, { it.id.toLongOrNull() ?: Long.MAX_VALUE }))
        flow.value = combined
        val maxId = serverMessages.mapNotNull { it.id.toLongOrNull() }.maxOrNull() ?: 0L
        if (maxId > 0L) {
            synchronized(lock) { knownLastMsgIds[chatId] = maxOf(knownLastMsgIds[chatId] ?: 0L, maxId) }
        }
        updateChatLastMessage(chatId, combined.lastOrNull())
    }

    private fun addOrReplaceMessage(chatId: String, replaceId: String, message: ChatMessage) {
        val flow = messageFlowFor(chatId)
        val without = flow.value.filterNot { it.id == replaceId || it.id == message.id }
        val updated = (without + message).sortedWith(
            compareBy<ChatMessage>({ it.sentAt }, { it.id.toLongOrNull() ?: Long.MAX_VALUE })
        )
        flow.value = updated
        updateChatLastMessage(chatId, updated.lastOrNull())
    }

    private fun removeMessage(chatId: String, messageId: String) {
        val flow = messageFlowFor(chatId)
        val updated = flow.value.filterNot { it.id == messageId }
        flow.value = updated
        updateChatLastMessage(chatId, updated.lastOrNull())
    }

    private fun updateChatLastMessage(chatId: String, last: ChatMessage?) {
        chatsState.update { list ->
            val target = list.firstOrNull { it.id == chatId } ?: return@update list
            list.map { if (it.id == chatId) target.copy(lastMessage = last) else it }
                .sortedByDescending { it.lastMessage?.sentAt }
        }
    }

    private fun upsertChat(chat: Chat) {
        chatsState.update { list ->
            val updated = if (list.any { it.id == chat.id }) {
                list.map { if (it.id == chat.id) chat else it }
            } else {
                list + chat
            }
            updated.sortedByDescending { it.lastMessage?.sentAt }
        }
    }

    private fun messageFlowFor(chatId: String): MutableStateFlow<List<ChatMessage>> = synchronized(lock) {
        messageFlows.getOrPut(chatId) { MutableStateFlow(emptyList()) }
    }

    private fun chatMutex(chatId: String): Mutex = synchronized(lock) {
        chatLocks.getOrPut(chatId) { Mutex() }
    }

    private fun parseChat(json: JSONObject): Chat {
        val id = json.getLong("id").toString()
        val companionId = json.getLong("companionId").toString()
        val companionHasAvatar = json.optBoolean("companionHasAvatar", false)
        val companionAvatarVersion = json.optLong("companionAvatarVersion", if (companionHasAvatar) 1L else 0L)
        val petId = json.getLong("petId").toString()
        val petHasPhoto = json.optBoolean("petHasPhoto", false)
        val petPhotoVersion = json.optLong("petPhotoVersion", if (petHasPhoto) 1L else 0L)
        val start = LocalDate.parse(json.getString("requestStart"))
        val end = LocalDate.parse(json.getString("requestEnd"))
        val lastMessage = json.optJSONObject("lastMessage")?.let(::parseMessage)
        return Chat(
            id = id,
            requestId = json.getLong("requestId").toString(),
            volunteerId = json.getLong("volunteerId").toString(),
            companionName = json.getString("companionName"),
            requestTitle = json.getString("requestTitle"),
            requestDates = "${start.format(DayMonthFormat)} – ${end.format(DayMonthFormat)}",
            companionAvatarUri = if (companionHasAvatar) "${api.baseUrl}/users/$companionId/avatar?v=$companionAvatarVersion" else null,
            petPhotoUri = if (petHasPhoto) "${api.baseUrl}/pets/$petId/photo?v=$petPhotoVersion" else null,
            lastMessage = lastMessage,
            unreadCount = json.optInt("unreadCount", 0),
            blocked = json.optBoolean("blocked", false),
            blockedByCompanion = json.optBoolean("blockedByCompanion", false),
            companionPhone = json.optStringOrEmpty("companionPhone")
        )
    }

    private fun parseMessage(json: JSONObject): ChatMessage {
        val chatId = json.getLong("chatId").toString()
        val epochMs = json.getLong("sentAtEpochMs")
        val sentAt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDateTime()
        val eventRaw = json.optStringOrEmpty("event")
        val event = eventRaw.takeIf { it.isNotBlank() }?.let { parseWireEnum<ChatEvent>(it) }
        val attachmentJson = json.optJSONObject("attachment")
        val attachment = attachmentJson?.let { att ->
            val attId = att.getLong("id").toString()
            ChatAttachment(
                kind = parseWireEnum<AttachmentKind>(att.getString("kind")),
                uri = "${api.baseUrl}/chats/$chatId/attachments/$attId",
                name = att.getString("name"),
                sizeBytes = att.getLong("sizeBytes"),
                width = att.optInt("width", 0),
                height = att.optInt("height", 0)
            )
        }
        return ChatMessage(
            id = json.getLong("id").toString(),
            chatId = chatId,
            senderRole = parseWireEnum<UserRole>(json.getString("senderRole")),
            text = json.optStringOrEmpty("text"),
            sentAt = sentAt,
            status = parseWireEnum<MessageStatus>(json.getString("status")),
            attachment = attachment,
            event = event
        )
    }

    private companion object {
        const val INCOMING_BUFFER = 32
        const val LONG_POLL_WAIT_MS = 10_000L
        const val BACKGROUND_PAUSE_MS = 1_500L
        const val ERROR_RETRY_MS = 3_000L
    }
}
