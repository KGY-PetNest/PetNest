package ru.hukm.petnest.plugins.validation

import java.util.Base64

object PhotoCodec {
    private const val MAX_PHOTO_BYTES = 10 * 1024 * 1024

    fun decodeBase64(raw: String): ByteArray {
        val bytes = try {
            Base64.getDecoder().decode(raw)
        } catch (_: IllegalArgumentException) {
            throw ValidationException(listOf("Некорректное фото"))
        }
        if (bytes.isEmpty()) throw ValidationException(listOf("Файл фото пустой"))
        if (bytes.size > MAX_PHOTO_BYTES) throw ValidationException(listOf("Фото слишком большое (максимум 10 МБ)"))
        if (detectContentType(bytes) == null) {
            throw ValidationException(listOf("Фото должно быть в формате JPEG, PNG или WebP"))
        }
        return bytes
    }

    fun detectContentType(bytes: ByteArray): String? = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte() -> "image/png"
        bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte()
            && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "image/webp"
        else -> null
    }
}
