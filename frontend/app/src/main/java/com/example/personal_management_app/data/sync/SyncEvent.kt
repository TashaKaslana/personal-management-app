package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.local.sync.SyncDomain

sealed interface SyncEvent {
    data class NoteConflictCopyCreated(
        val originalId: String,
        val copyId: String,
        val title: String
    ) : SyncEvent

    data class NoteRestoredAsCopy(
        val originalId: String,
        val copyId: String,
        val title: String
    ) : SyncEvent

    data class NoteAccessRevokedCopyCreated(
        val originalId: String,
        val copyId: String,
        val title: String
    ) : SyncEvent

    data class NotificationActionExpired(
        val notificationId: String,
        val message: String
    ) : SyncEvent

    data class AuthExpired(val message: String) : SyncEvent

    data class SyncFailed(
        val domain: SyncDomain,
        val message: String
    ) : SyncEvent

    data class SyncCompleted(val userId: String) : SyncEvent
}
