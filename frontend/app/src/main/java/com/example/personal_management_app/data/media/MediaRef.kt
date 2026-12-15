package com.example.personal_management_app.data.media

import java.util.Locale
import java.util.UUID

object MediaRef {
    const val MEDIA_URI_PREFIX = "media://"
    private val MEDIA_REF_REGEX = Regex("""media://([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})""")

    fun toMediaRef(mediaId: String): String = "$MEDIA_URI_PREFIX$mediaId"

    fun isMediaRef(uri: String?): Boolean = extractMediaId(uri) != null

    fun extractMediaId(uri: String?): String? {
        if (uri.isNullOrBlank()) return null
        val trimmed = uri.trim()
        if (!trimmed.startsWith(MEDIA_URI_PREFIX)) return null
        val candidate = trimmed.removePrefix(MEDIA_URI_PREFIX).trim()
        return runCatching { UUID.fromString(candidate).toString() }.getOrNull()
    }

    /**
     * Extracts all unique canonical `media://<uuid>` IDs referenced in a note's
     * background theme and JSON content document.
     */
    fun extractMediaIdsFromNote(backgroundColor: String?, contentJson: String?): List<String> {
        val ids = LinkedHashSet<String>()
        if (!backgroundColor.isNullOrBlank()) {
            MEDIA_REF_REGEX.findAll(backgroundColor).forEach { ids.add(it.groupValues[1]) }
        }
        if (!contentJson.isNullOrBlank()) {
            MEDIA_REF_REGEX.findAll(contentJson).forEach { ids.add(it.groupValues[1]) }
        }
        return ids.toList()
    }

    fun extensionForMime(mimeType: String?): String {
        return when (mimeType?.trim()?.lowercase(Locale.ROOT)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic" -> "heic"
            "audio/mp4" -> "m4a"
            "audio/mpeg" -> "mp3"
            "audio/ogg" -> "ogg"
            "audio/wav" -> "wav"
            "audio/webm" -> "webm"
            else -> "jpg"
        }
    }

    fun mimeForExtension(ext: String?): String {
        return when (ext?.trim()?.lowercase(Locale.ROOT)) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "webm" -> "audio/webm"
            else -> "image/jpeg"
        }
    }
}
