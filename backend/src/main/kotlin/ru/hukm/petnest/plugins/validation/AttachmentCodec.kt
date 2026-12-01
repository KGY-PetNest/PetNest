package ru.hukm.petnest.plugins.validation

import ru.hukm.petnest.modules.chats.AttachmentKind

object AttachmentCodec {
    private const val MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024

    fun validate(requestedKind: AttachmentKind?, bytes: ByteArray): Pair<AttachmentKind, String> {
        if (bytes.isEmpty()) throw ValidationException(listOf("Файл вложения пустой"))
        if (bytes.size > MAX_ATTACHMENT_BYTES) {
            throw ValidationException(listOf("Файл слишком большой (максимум 20 МБ)"))
        }
        val imageType = PhotoCodec.detectContentType(bytes)
        val pdf = isPdf(bytes)
        return when (requestedKind) {
            AttachmentKind.IMAGE -> {
                val mime = imageType ?: throw ValidationException(listOf("Фото должно быть в формате JPEG, PNG или WebP"))
                AttachmentKind.IMAGE to mime
            }
            AttachmentKind.PDF -> {
                if (!pdf) throw ValidationException(listOf("Файл должен быть корректным PDF-документом"))
                AttachmentKind.PDF to "application/pdf"
            }
            null -> when {
                imageType != null -> AttachmentKind.IMAGE to imageType
                pdf -> AttachmentKind.PDF to "application/pdf"
                else -> throw ValidationException(listOf("Поддерживаются только изображения и PDF"))
            }
        }
    }

    private fun isPdf(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x25.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x44.toByte() &&
            bytes[3] == 0x46.toByte()
}
