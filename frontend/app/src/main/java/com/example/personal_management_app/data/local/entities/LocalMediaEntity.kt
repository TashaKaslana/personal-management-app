package com.example.personal_management_app.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MediaScopeValues {
    const val AVATAR = "AVATAR"
    const val NOTE_IMAGE = "NOTE_IMAGE"
    const val NOTE_THEME = "NOTE_THEME"
    const val NOTE_AUDIO = "NOTE_AUDIO"
}

object MediaUploadState {
    const val PENDING_UPLOAD = "PENDING_UPLOAD"
    const val UPLOADING = "UPLOADING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "local_media",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["noteId"]),
        Index(value = ["uploadState"])
    ]
)
data class LocalMediaEntity(
    @PrimaryKey val mediaId: String,
    val userId: String,
    val noteId: String? = null,
    val scope: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String,
    val uploadState: String = MediaUploadState.PENDING_UPLOAD,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
