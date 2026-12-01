package com.example.pet.data.repository

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.ByteString.Companion.encodeUtf8
import java.io.File

object AttachmentLoader {
    private const val CACHE_DIR = "chat_cache"

    @Volatile
    private var apiClient: ApiClient? = null

    @Volatile
    private var authPrefix: String = RemoteAuthRepository.BASE_URL

    @Volatile
    private var appCacheDir: File? = null

    private val locks = HashMap<String, Mutex>()

    fun configure(api: ApiClient, context: Context) {
        apiClient = api
        authPrefix = api.baseUrl.trimEnd('/')
        appCacheDir = File(context.applicationContext.cacheDir, CACHE_DIR)
        clear()
    }

    fun clear() {
        appCacheDir?.deleteRecursively()
        synchronized(locks) { locks.clear() }
    }

    suspend fun resolveFile(context: Context, uri: String, extension: String = "bin"): File? {
        if (!uri.startsWith("http://") && !uri.startsWith("https://")) {
            return Uri.parse(uri).path?.let(::File)?.takeIf { it.exists() }
        }
        val dir = appCacheDir ?: File(context.applicationContext.cacheDir, CACHE_DIR)
        val fileName = "${uri.encodeUtf8().sha256().hex()}.$extension"
        val target = File(dir, fileName)
        if (target.exists() && target.length() > 0L) return target
        val mutex = synchronized(locks) { locks.getOrPut(fileName) { Mutex() } }
        return mutex.withLock {
            if (target.exists() && target.length() > 0L) return@withLock target
            val ok = apiClient?.downloadToFile(
                url = uri,
                target = target,
                includeSession = uri.startsWith(authPrefix)
            ) ?: false
            if (ok && target.exists()) target else null
        }
    }
}
