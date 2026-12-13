package com.example.personal_management_app.data.realtime

import kotlinx.serialization.Serializable

enum class LiveConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    OFFLINE,
    REVOKED,
    UNAVAILABLE
}

@Serializable
data class CollaboratorPresence(
    val userId: String,
    val displayName: String,
    val role: String,
    val focusedBlockId: String? = null,
    val isTyping: Boolean = false
)

@Serializable
data class LiveNoteOp(
    val opType: String,
    val baseVersion: Long,
    val liveSeq: Long,
    val clientId: String,
    val blockId: String? = null,
    val title: String? = null,
    val contentJson: String? = null,
    val backgroundColor: String? = null
)

@Serializable
data class NoteCommittedPayload(
    val noteId: String,
    val version: Long,
    val updatedBy: String? = null,
    val updatedAt: String? = null,
    val contentHash: String? = null
)

@Serializable
data class NoteAccessChangedPayload(
    val noteId: String,
    val targetUserId: String,
    val newRole: String? = null,
    val version: Long
)
