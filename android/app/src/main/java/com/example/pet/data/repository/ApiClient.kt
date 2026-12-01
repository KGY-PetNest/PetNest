package com.example.pet.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class HttpResult(
    val code: Int,
    val body: String,
    val sessionId: String?
)

inline fun <T> runNetworkCall(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

class ApiClient(
    val baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
    private val sessionProvider: () -> String? = { null }
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun send(
        method: String,
        path: String,
        body: JSONObject? = null,
        session: String? = sessionProvider()
    ): HttpResult = withContext(Dispatchers.IO) {
        val requestBody = when {
            body != null -> body.toString().toRequestBody(jsonType)
            method == "POST" || method == "PUT" || method == "PATCH" -> "".toRequestBody(jsonType)
            else -> null
        }
        val request = Request.Builder()
            .url(baseUrl + path)
            .method(method, requestBody)
            .apply { if (session != null) header("X-Session-Id", session) }
            .build()
        client.newCall(request).execute().use {
            HttpResult(it.code, it.body?.string().orEmpty(), it.header("X-Session-Id"))
        }
    }

    suspend fun getBytes(url: String, includeSession: Boolean = false): ByteArray? =
        withContext(Dispatchers.IO) {
            val session = if (includeSession) sessionProvider() else null
            val request = Request.Builder()
                .url(url)
                .get()
                .apply { if (session != null) header("X-Session-Id", session) }
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        }

    suspend fun sendMultipart(
        path: String,
        fields: Map<String, String>,
        filePartName: String? = null,
        fileName: String? = null,
        contentType: String? = null,
        fileBytes: ByteArray? = null,
        session: String? = sessionProvider()
    ): HttpResult = withContext(Dispatchers.IO) {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
        fields.forEach { (key, value) -> builder.addFormDataPart(key, value) }
        if (filePartName != null && fileBytes != null) {
            builder.addFormDataPart(
                filePartName,
                fileName?.ifBlank { null } ?: "file",
                fileBytes.toRequestBody(contentType?.toMediaTypeOrNull())
            )
        }
        val request = Request.Builder()
            .url(baseUrl + path)
            .post(builder.build())
            .apply { if (session != null) header("X-Session-Id", session) }
            .build()
        client.newCall(request).execute().use {
            HttpResult(it.code, it.body?.string().orEmpty(), it.header("X-Session-Id"))
        }
    }

    suspend fun downloadToFile(url: String, target: File, includeSession: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val session = if (includeSession) sessionProvider() else null
            val request = Request.Builder()
                .url(url)
                .get()
                .apply { if (session != null) header("X-Session-Id", session) }
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                val stream = response.body?.byteStream() ?: return@withContext false
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                try {
                    stream.use { src ->
                        FileOutputStream(tmp).use { dst -> src.copyTo(dst) }
                    }
                    if (target.exists()) target.delete()
                    tmp.renameTo(target)
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            }
        }

    fun errorText(response: HttpResult): String = runCatching {
        val errors = JSONObject(response.body).getJSONArray("errors")
        (0 until errors.length()).joinToString("\n") { errors.getString(it) }
    }.getOrDefault("Ошибка ${response.code}")

    fun errorCode(response: HttpResult): String? = runCatching {
        JSONObject(response.body).optStringOrEmpty("code").ifBlank { null }
    }.getOrNull()

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
