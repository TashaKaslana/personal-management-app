package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.local.sync.SyncState
import java.util.UUID

/**
 * Pure conflict-comparison and copy-construction logic for Note synchronization.
 */
object NoteConflictResolver {

    private const val CONFLICT_SUFFIX = " (Conflict Copy)"

    /**
     * Returns true when the user-editable content fields match between local and remote versions.
     * Used for Case 3 (version mismatch caused only by metadata changes like pin/archive/reminder).
     */
    fun hasSameContent(local: NoteEntity, remote: NoteEntity): Boolean {
        return local.title == remote.title &&
            local.content == remote.content &&
            local.titleStyle == remote.titleStyle &&
            local.contentStyle == remote.contentStyle &&
            local.backgroundColor == remote.backgroundColor
    }

    /**
     * Creates a local Conflict Copy preserving the user's offline edits while allowing
     * the original note ID to fast-forward to the server version.
     */
    fun buildConflictCopy(
        local: NoteEntity,
        userId: String,
        newId: String = UUID.randomUUID().toString(),
        now: Long = System.currentTimeMillis()
    ): NoteEntity {
        val baseTitle = local.title.ifBlank { "Untitled" }
        val copyTitle = if (baseTitle.endsWith(CONFLICT_SUFFIX)) {
            baseTitle
        } else {
            "$baseTitle$CONFLICT_SUFFIX"
        }
        return local.copy(
            id = newId,
            userId = userId,
            ownerId = userId,
            accessRole = "OWNER",
            collaboratorCount = 0,
            title = copyTitle,
            deletedAt = null,
            serverVersion = null,
            syncState = SyncState.PENDING_CREATE,
            updatedAtLocal = now,
            isConflictCopy = true
        )
    }

    /**
     * Rescues unsynced local edits into a brand-new personal note when the remote note was
     * deleted (404) or collaborator access was revoked (403).
     */
    fun buildRescuedCopy(
        local: NoteEntity,
        userId: String,
        newId: String = UUID.randomUUID().toString(),
        now: Long = System.currentTimeMillis()
    ): NoteEntity {
        return local.copy(
            id = newId,
            userId = userId,
            ownerId = userId,
            accessRole = "OWNER",
            collaboratorCount = 0,
            deletedAt = null,
            serverVersion = null,
            syncState = SyncState.PENDING_CREATE,
            updatedAtLocal = now,
            isConflictCopy = false
        )
    }
}
