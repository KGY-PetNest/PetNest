package com.example.pet.data.repository

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PhotoLoader {
    private val cache = LruCache<String, ImageBitmap>(48)

    @Volatile
    private var apiClient: ApiClient? = null

    @Volatile
    private var authPrefix: String = RemoteAuthRepository.BASE_URL

    fun configure(api: ApiClient) {
        apiClient = api
        authPrefix = api.baseUrl.trimEnd('/')
        clear()
    }

    fun clear() {
        cache.evictAll()
    }

    suspend fun load(context: Context, photoUri: String): ImageBitmap? {
        cache.get(photoUri)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                if (photoUri.startsWith("http://") || photoUri.startsWith("https://")) {
                    val bytes = apiClient?.getBytes(
                        url = photoUri,
                        includeSession = photoUri.startsWith(authPrefix)
                    )
                    bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                } else {
                    context.contentResolver.openInputStream(Uri.parse(photoUri))?.use {
                        BitmapFactory.decodeStream(it)?.asImageBitmap()
                    }
                }
            }.getOrNull()
        }
        if (bitmap != null) {
            cache.put(photoUri, bitmap)
        }
        return bitmap
    }
}
