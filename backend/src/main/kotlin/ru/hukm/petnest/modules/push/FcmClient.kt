package ru.hukm.petnest.modules.push

import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Base64

enum class FcmSendResult {
    SENT,
    UNREGISTERED,
    SKIPPED,
    FAILED
}

private class ServiceAccountCredentials(
    val projectId: String,
    val clientEmail: String,
    val privateKey: PrivateKey,
)

object FcmClient {
    private const val SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
    private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    private const val REFRESH_MARGIN_SEC = 60L

    private val logger = LoggerFactory.getLogger(FcmClient::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private val base64Url = Base64.getUrlEncoder().withoutPadding()
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()
    private val tokenMutex = Mutex()

    @Volatile
    private var credentials: ServiceAccountCredentials? = null

    @Volatile
    private var cachedAccessToken: String? = null

    @Volatile
    private var cachedExpiresAtSec: Long = 0L

    fun configure(rawOrPath: String?) {
        val candidate = rawOrPath?.trim()?.takeIf { it.isNotEmpty() }
            ?: System.getenv("FIREBASE_CREDENTIALS")?.trim()?.takeIf { it.isNotEmpty() }
        if (candidate == null) {
            credentials = null
            logger.info("FCM push sender disabled: FIREBASE_CREDENTIALS is not set")
            return
        }
        credentials = runCatching {
            val content = if (candidate.startsWith("{")) candidate else File(candidate).readText()
            val obj = json.parseToJsonElement(content).jsonObject
            val projectId = obj["project_id"]?.jsonPrimitive?.content ?: error("missing project_id")
            val clientEmail = obj["client_email"]?.jsonPrimitive?.content ?: error("missing client_email")
            val privateKeyPem = obj["private_key"]?.jsonPrimitive?.content ?: error("missing private_key")
            ServiceAccountCredentials(projectId, clientEmail, parsePrivateKey(privateKeyPem))
        }.onFailure { err ->
            logger.warn("Failed to load Firebase credentials: {}", err.message)
        }.getOrNull()
    }

    suspend fun sendDataMessage(token: String, data: Map<String, String>): FcmSendResult {
        val creds = credentials ?: return FcmSendResult.SKIPPED
        val accessToken = getAccessToken(creds) ?: return FcmSendResult.FAILED
        val first = postMessage(creds, accessToken, token, data)
        if (first == FcmSendResult.FAILED) {
            return first
        }
        return first
    }

    private suspend fun getAccessToken(creds: ServiceAccountCredentials, forceRefresh: Boolean = false): String? =
        tokenMutex.withLock {
            val now = Instant.now().epochSecond
            val existing = cachedAccessToken
            if (!forceRefresh && existing != null && now < cachedExpiresAtSec - REFRESH_MARGIN_SEC) {
                return@withLock existing
            }
            val jwt = buildJwt(creds, now)
            val formBody = "grant_type=" +
                URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", Charsets.UTF_8) +
                "&assertion=" + URLEncoder.encode(jwt, Charsets.UTF_8)
            val request = HttpRequest.newBuilder(URI.create(TOKEN_ENDPOINT))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(formBody))
                .build()
            val response = runCatching {
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
            }.onFailure { err ->
                logger.warn("FCM token exchange failed: {}", err.message)
            }.getOrNull() ?: return@withLock null
            if (response.statusCode() !in 200..299) {
                logger.warn("FCM token exchange HTTP {}", response.statusCode())
                return@withLock null
            }
            val parsed = json.parseToJsonElement(response.body()).jsonObject
            val accessToken = parsed["access_token"]?.jsonPrimitive?.content ?: return@withLock null
            val expiresIn = parsed["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
            cachedAccessToken = accessToken
            cachedExpiresAtSec = now + expiresIn
            accessToken
        }

    private suspend fun postMessage(
        creds: ServiceAccountCredentials,
        accessToken: String,
        deviceToken: String,
        data: Map<String, String>,
        allowAuthRetry: Boolean = true,
    ): FcmSendResult {
        val payload = buildJsonObject {
            putJsonObject("message") {
                put("token", deviceToken)
                putJsonObject("data") {
                    data.forEach { (k, v) -> put(k, v) }
                }
                putJsonObject("android") {
                    put("priority", "HIGH")
                }
            }
        }.toString()
        val endpoint = "https://fcm.googleapis.com/v1/projects/${creds.projectId}/messages:send"
        val request = HttpRequest.newBuilder(URI.create(endpoint))
            .header("Authorization", "Bearer $accessToken")
            .header("Content-Type", "application/json; charset=utf-8")
            .timeout(Duration.ofSeconds(10))
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()
        val response = runCatching {
            httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        }.onFailure { err ->
            logger.warn("FCM send failed: {}", err.message)
        }.getOrNull() ?: return FcmSendResult.FAILED

        val status = response.statusCode()
        val body = response.body()
        return when {
            status in 200..299 -> FcmSendResult.SENT
            status == 401 && allowAuthRetry -> {
                val refreshed = getAccessToken(creds, forceRefresh = true) ?: return FcmSendResult.FAILED
                postMessage(creds, refreshed, deviceToken, data, allowAuthRetry = false)
            }
            status == 404 || body.contains("UNREGISTERED") -> FcmSendResult.UNREGISTERED
            else -> {
                logger.warn("FCM send HTTP {}: {}", status, body)
                FcmSendResult.FAILED
            }
        }
    }

    private fun buildJwt(creds: ServiceAccountCredentials, nowSec: Long): String {
        val header = """{"alg":"RS256","typ":"JWT"}"""
        val claims = buildJsonObject {
            put("iss", creds.clientEmail)
            put("scope", SCOPE)
            put("aud", TOKEN_ENDPOINT)
            put("iat", nowSec)
            put("exp", nowSec + 3600L)
        }.toString()
        val input = "${base64Url.encodeToString(header.toByteArray(Charsets.UTF_8))}.${
            base64Url.encodeToString(claims.toByteArray(Charsets.UTF_8))
        }"
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(creds.privateKey)
            update(input.toByteArray(Charsets.UTF_8))
        }.sign()
        return "$input.${base64Url.encodeToString(signature)}"
    }

    private fun parsePrivateKey(pem: String): PrivateKey {
        val cleaned = pem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace(Regex("\\s"), "")
        val der = Base64.getDecoder().decode(cleaned)
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
    }
}
