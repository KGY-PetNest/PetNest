package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import ru.hukm.petnest.modules.chats.AttachmentKind
import ru.hukm.petnest.modules.chats.ChatEventBus
import ru.hukm.petnest.modules.chats.ChatReportRequest
import ru.hukm.petnest.modules.chats.ChatService
import ru.hukm.petnest.modules.chats.IncomingAttachmentUpload
import ru.hukm.petnest.modules.chats.OpenChatRequest
import ru.hukm.petnest.plugins.sessions.currentUserId
import ru.hukm.petnest.plugins.validation.ValidationException
import java.io.ByteArrayOutputStream

private const val MULTIPART_FORM_LIMIT = 25L * 1024 * 1024
private const val ATTACHMENT_READ_CAP = 20 * 1024 * 1024 + 1
private const val READ_BUFFER_BYTES = 16 * 1024
private const val DEFAULT_WAIT_MS = 10_000L

fun Route.useChatsRoute() {
    route("/chats") {
        get {
            call.respond(ChatService.list(call.currentUserId()))
        }

        get("/events") {
            val userId = call.currentUserId()
            val afterToken = call.request.queryParameters["afterToken"]
            val waitMs = call.request.queryParameters["waitMs"]?.toLongOrNull() ?: DEFAULT_WAIT_MS
            call.respond(ChatEventBus.waitForChange(userId, afterToken, waitMs))
        }

        post {
            val userId = call.currentUserId()
            val dto = call.receive<OpenChatRequest>()
            call.respond(ChatService.openChat(userId, dto))
        }

        route("/{id}") {
            delete {
                val userId = call.currentUserId()
                ChatService.deleteChat(userId, chatId(call))
                call.respond(HttpStatusCode.NoContent)
            }

            get("/messages") {
                val userId = call.currentUserId()
                val afterId = call.request.queryParameters["afterId"]?.toLongOrNull() ?: 0L
                call.respond(ChatService.getMessages(userId, chatId(call), afterId))
            }

            post("/messages") {
                val userId = call.currentUserId()
                val chatId = chatId(call)
                val (text, upload) = readMessageMultipart(call)
                val created = ChatService.sendMessage(userId, chatId, text, upload)
                call.respond(HttpStatusCode.Created, created)
            }

            get("/attachments/{attachmentId}") {
                val userId = call.currentUserId()
                val file = ChatService.getAttachment(userId, chatId(call), attachmentId(call))
                call.response.header(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Inline
                        .withParameter(ContentDisposition.Parameters.FileName, file.fileName)
                        .toString(),
                )
                call.response.header(HttpHeaders.CacheControl, "private, max-age=86400")
                call.respondBytes(file.data, ContentType.parse(file.contentType))
            }

            post("/read") {
                val userId = call.currentUserId()
                ChatService.markRead(userId, chatId(call))
                call.respond(HttpStatusCode.NoContent)
            }

            post("/block") {
                val userId = call.currentUserId()
                ChatService.setBlocked(userId, chatId(call), blocked = true)
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/block") {
                val userId = call.currentUserId()
                ChatService.setBlocked(userId, chatId(call), blocked = false)
                call.respond(HttpStatusCode.NoContent)
            }

            post("/report") {
                val userId = call.currentUserId()
                val dto = call.receive<ChatReportRequest>()
                ChatService.reportChat(userId, chatId(call), dto)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

private suspend fun readMessageMultipart(call: RoutingCall): Pair<String, IncomingAttachmentUpload?> {
    var text = ""
    var kindRaw: String? = null
    var width = 0
    var height = 0
    var fileName = ""
    var fileBytes: ByteArray? = null

    val multipart = call.receiveMultipart(formFieldLimit = MULTIPART_FORM_LIMIT)
    multipart.forEachPart { part ->
        try {
            when (part) {
                is PartData.FormItem -> when (part.name) {
                    "text" -> text = part.value
                    "kind" -> kindRaw = part.value
                    "width" -> width = part.value.toIntOrNull() ?: 0
                    "height" -> height = part.value.toIntOrNull() ?: 0
                }
                is PartData.FileItem -> if (part.name == "file") {
                    fileName = part.originalFileName.orEmpty()
                    fileBytes = readCappedBytes(part.provider())
                }
                else -> Unit
            }
        } finally {
            part.dispose()
        }
    }

    val requestedKind = kindRaw?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        AttachmentKind.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: throw ValidationException(listOf("Неизвестный тип вложения"))
    }
    val upload = fileBytes?.let { bytes ->
        IncomingAttachmentUpload(
            requestedKind = requestedKind,
            fileName = fileName,
            width = width,
            height = height,
            bytes = bytes,
        )
    }
    return text to upload
}

private suspend fun readCappedBytes(channel: ByteReadChannel): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(READ_BUFFER_BYTES)
    while (true) {
        val read = channel.readAvailable(buffer, 0, buffer.size)
        if (read < 0) break
        if (read == 0) continue
        val nextSize = out.size() + read
        if (nextSize >= ATTACHMENT_READ_CAP) {
            out.write(buffer, 0, ATTACHMENT_READ_CAP - out.size())
            return out.toByteArray()
        }
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

private fun chatId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id чата"))

private fun attachmentId(call: RoutingCall): Long =
    call.parameters["attachmentId"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id вложения"))
