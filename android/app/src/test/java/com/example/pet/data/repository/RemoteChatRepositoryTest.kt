package com.example.pet.data.repository

import com.example.pet.data.AttachmentKind
import com.example.pet.data.ChatAttachment
import com.example.pet.data.ChatEvent
import com.example.pet.data.MessageStatus
import com.example.pet.data.ReportReason
import com.example.pet.data.UserRole
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

private class RecordedChatCall(
    val method: String,
    val path: String,
    val query: String?,
    val contentType: String?,
    val bodyBytes: ByteArray
) {
    val bodyText: String get() = bodyBytes.toString(Charsets.UTF_8)
}

class RemoteChatRepositoryTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val calls = mutableListOf<RecordedChatCall>()
    private var handler: (RecordedChatCall, HttpExchange) -> Unit = { _, ex ->
        respond(ex, 404, """{"errors":["not found"]}""")
    }

    @Before
    fun setUp() {
        calls.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val bodyBytes = ex.requestBody.readBytes()
            val recorded = RecordedChatCall(
                method = ex.requestMethod,
                path = ex.requestURI.path,
                query = ex.requestURI.query,
                contentType = ex.requestHeaders.getFirst("Content-Type"),
                bodyBytes = bodyBytes
            )
            calls.add(recorded)
            handler(recorded, ex)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun respond(ex: HttpExchange, code: Int, body: String = "") {
        if (body.isNotEmpty()) ex.responseHeaders.add("Content-Type", "application/json")
        val bytes = body.toByteArray()
        if (bytes.isEmpty()) {
            ex.sendResponseHeaders(code, -1)
        } else {
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
    }

    private fun chatJson(
        id: Long = 10,
        requestId: Long = 55,
        volunteerId: Long = 77,
        companionId: Long = 77,
        unreadCount: Int = 1,
        blocked: Boolean = false,
        blockedByCompanion: Boolean = false,
        lastMessageJson: String? = null
    ): String = """
        {
          "id": $id,
          "requestId": $requestId,
          "volunteerId": $volunteerId,
          "companionId": $companionId,
          "companionName": "Петрова Мария Ивановна",
          "companionHasAvatar": true,
          "companionAvatarVersion": 3,
          "companionPhone": "9261112233",
          "requestTitle": "Барсик",
          "requestStart": "2026-12-01",
          "requestEnd": "2026-12-05",
          "petId": 42,
          "petHasPhoto": true,
          "petPhotoVersion": 2,
          "lastMessage": ${lastMessageJson ?: "null"},
          "unreadCount": $unreadCount,
          "blocked": $blocked,
          "blockedByCompanion": $blockedByCompanion
        }
    """.trimIndent()

    private fun msgJson(
        id: Long,
        chatId: Long = 10,
        senderRole: String = "OWNER",
        text: String = "Привет",
        sentAtEpochMs: Long = 1_764_410_000_000L,
        status: String = "SENT",
        attachmentId: Long? = null,
        event: String? = null
    ): String {
        val att = if (attachmentId == null) {
            "null"
        } else {
            """{"id":$attachmentId,"kind":"IMAGE","name":"cat.jpg","sizeBytes":1234,"width":800,"height":600}"""
        }
        val ev = event?.let { "\"$it\"" } ?: "null"
        return """
            {
              "id": $id,
              "chatId": $chatId,
              "senderRole": "$senderRole",
              "text": "$text",
              "sentAtEpochMs": $sentAtEpochMs,
              "status": "$status",
              "attachment": $att,
              "event": $ev
            }
        """.trimIndent()
    }

    @Test
    fun `openChat refresh send multipart and resend work cleanly`() = runBlocking {
        var failNextSend = true
        val serverMessages = mutableListOf(
            msgJson(id = 101, senderRole = "VOLUNTEER", text = "Здравствуйте")
        )
        handler = { req, ex ->
            when {
                req.method == "POST" && req.path == "/chats" -> {
                    respond(ex, 200, chatJson(unreadCount = 0))
                }
                req.method == "GET" && req.path == "/chats" -> {
                    respond(ex, 200, "[${chatJson(lastMessageJson = serverMessages.lastOrNull())}]")
                }
                req.method == "GET" && req.path == "/chats/10/messages" -> {
                    respond(ex, 200, "[${serverMessages.joinToString(",")}]")
                }
                req.method == "POST" && req.path == "/chats/10/messages" -> {
                    if (failNextSend) {
                        failNextSend = false
                        respond(ex, 500, """{"errors":["Ошибка сервера"]}""")
                    } else {
                        val created = msgJson(
                            id = 102,
                            senderRole = "OWNER",
                            text = "Фото кота",
                            status = "SENT",
                            attachmentId = 301
                        )
                        serverMessages += created
                        respond(ex, 201, created)
                    }
                }
                else -> respond(ex, 404, """{"errors":["not found"]}""")
            }
        }

        val sampleBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
        val repo = RemoteChatRepository(
            api = ApiClient(baseUrl) { "sid-chat" },
            attachmentBytesReader = { uri -> if (uri == "file:///tmp/cat.jpg") sampleBytes else null }
        )

        val opened = repo.openChat(UserRole.Owner, "55", "77")
        assertTrue(opened.isSuccess)
        val chat = opened.getOrThrow()
        assertEquals("10", chat.id)
        assertEquals("$baseUrl/users/77/avatar?v=3", chat.companionAvatarUri)
        assertEquals("$baseUrl/pets/42/photo?v=2", chat.petPhotoUri)
        assertEquals("9261112233", chat.companionPhone)

        assertTrue(repo.ensureMessagesLoaded("10").isSuccess)
        assertEquals(1, repo.messages("10").value.size)

        val attachment = ChatAttachment(
            kind = AttachmentKind.Image,
            uri = "file:///tmp/cat.jpg",
            name = "cat.jpg",
            sizeBytes = sampleBytes.size.toLong(),
            width = 800,
            height = 600
        )
        assertTrue(repo.send("10", UserRole.Owner, "Фото кота", attachment).isSuccess)
        val afterFail = repo.messages("10").value
        assertEquals(2, afterFail.size)
        val failedMsg = afterFail.last()
        assertEquals(MessageStatus.Failed, failedMsg.status)

        assertTrue(repo.resend("10", failedMsg.id).isSuccess)
        val afterResend = repo.messages("10").value
        assertEquals(2, afterResend.size)
        val sentMsg = afterResend.last()
        assertEquals("102", sentMsg.id)
        assertEquals(MessageStatus.Sent, sentMsg.status)
        assertEquals("$baseUrl/chats/10/attachments/301", sentMsg.attachment?.uri)

        val uploadCall = calls.last { it.method == "POST" && it.path == "/chats/10/messages" }
        assertTrue(uploadCall.contentType?.startsWith("multipart/form-data") == true)
        assertTrue(uploadCall.bodyText.contains("Фото кота"))
        assertTrue(uploadCall.bodyText.contains("IMAGE"))
        assertTrue(uploadCall.bodyText.contains("800"))
    }

    @Test
    fun `read block unblock report delete and incoming notification emit cleanly`() = runBlocking {
        var blocked = false
        var chatDeleted = false
        val messages = mutableListOf(
            msgJson(id = 201, senderRole = "OWNER", text = "Привет", status = "SENT")
        )
        handler = { req, ex ->
            when {
                req.method == "GET" && req.path == "/chats" -> {
                    val list = if (chatDeleted) emptyList() else listOf(
                        chatJson(
                            id = 20,
                            blocked = blocked,
                            unreadCount = if (messages.last().contains("VOLUNTEER")) 1 else 0,
                            lastMessageJson = messages.last()
                        )
                    )
                    respond(ex, 200, "[${list.joinToString(",")}]")
                }
                req.method == "GET" && req.path == "/chats/20/messages" -> {
                    respond(ex, 200, "[${messages.joinToString(",")}]")
                }
                req.method == "POST" && req.path == "/chats/20/read" -> respond(ex, 204)
                req.method == "POST" && req.path == "/chats/20/block" -> {
                    blocked = true
                    respond(ex, 204)
                }
                req.method == "DELETE" && req.path == "/chats/20/block" -> {
                    blocked = false
                    respond(ex, 204)
                }
                req.method == "POST" && req.path == "/chats/20/report" -> respond(ex, 204)
                req.method == "DELETE" && req.path == "/chats/20" -> {
                    chatDeleted = true
                    respond(ex, 204)
                }
                else -> respond(ex, 404, """{"errors":["not found"]}""")
            }
        }

        val repo = RemoteChatRepository(api = ApiClient(baseUrl) { "sid-chat" })
        repo.setActiveRole(UserRole.Owner)
        assertTrue(repo.refresh().isSuccess)
        assertEquals(1, repo.chats(UserRole.Owner).value.size)

        val incomingDeferred = async {
            withTimeout(2_000L) { repo.incoming.first() }
        }
        messages += msgJson(id = 202, senderRole = "VOLUNTEER", text = "Договорились!")
        assertTrue(repo.refresh().isSuccess)
        val incoming = incomingDeferred.await()
        assertEquals("20", incoming.chat.id)
        assertEquals("202", incoming.message.id)
        assertEquals("Договорились!", incoming.message.text)

        repo.markRead("20")
        assertEquals(0, repo.chats(UserRole.Owner).value.single().unreadCount)

        assertTrue(repo.block("20").isSuccess)
        assertTrue(repo.chats(UserRole.Owner).value.single().blocked)

        assertTrue(repo.unblock("20").isSuccess)
        assertFalse(repo.chats(UserRole.Owner).value.single().blocked)

        assertTrue(repo.report("20", ReportReason.Spam, "Спам сообщения").isSuccess)
        val reportCall = calls.last { it.path == "/chats/20/report" }
        val reportJson = JSONObject(reportCall.bodyText)
        assertEquals("SPAM", reportJson.getString("reason"))
        assertEquals("Спам сообщения", reportJson.getString("comment"))

        assertTrue(repo.delete("20").isSuccess)
        assertTrue(repo.chats(UserRole.Owner).value.isEmpty())
    }
}
