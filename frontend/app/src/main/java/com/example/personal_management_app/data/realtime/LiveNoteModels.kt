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
    val avatarUrl: String? = null,
    val focusedBlockId: String? = null,
    val isTyping: Boolean = false,
    val focusTarget: String? = null,
    val selectionStart: Int? = null,
    val selectionEnd: Int? = null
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

/**
 * Safe inline Base64 size ceiling for Ably messages (well below Ably's 64 KB frame limit).
 * Deltas exceeding this threshold bypass Ably and sync directly over HTTP CRDT checkpointing.
 */
const val MAX_ABLY_CRDT_DELTA_BASE64_CHARS = 48 * 1024

@Serializable
data class CrdtDeltaPayload(
    val clientId: String,
    val deltaBase64: String
)

@Serializable
data class CrdtSyncReqPayload(
    val clientId: String,
    val headsBase64: List<String> = emptyList()
)

@Serializable
data class CrdtSyncResPayload(
    val clientId: String,
    val targetClientId: String,
    val deltaBase64: String
)

@Serializable
data class CrdtCheckpointPayload(
    val noteId: String,
    val version: Long,
    val updatedBy: String? = null,
    val updatedAt: String? = null,
    val deltaBase64: String? = null,
    val checkpointUrl: String? = null
)
