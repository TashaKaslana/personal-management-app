package com.example.personal_management_app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.dtos.NoteTextStyle

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val userId: String = "",
    val ownerId: String = "",
    val accessRole: String = "OWNER",
    val collaboratorCount: Int = 0,
    val title: String,
    val titleStyle: NoteTextStyle,
    val content: String,
    val contentStyle: NoteTextStyle,
    val tags: List<String> = emptyList(),
    val backgroundColor: String,
    val isPinned: Boolean = false,
    val archivedAt: Long? = null,
    val deletedAt: Long? = null,
    val reminder: NoteReminder? = null,
    /** Strictly server-owned JPA @Version (`null` until created on server). Never incremented locally. */
    val serverVersion: Long? = null,
    val syncState: SyncState = SyncState.SYNCED,
    val updatedAtLocal: Long = System.currentTimeMillis(),
    val isConflictCopy: Boolean = false,
    /** Local Automerge CRDT replica binary snapshot (Room v7). */
    val crdtState: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NoteEntity) return false

        if (id != other.id) return false
        if (userId != other.userId) return false
        if (ownerId != other.ownerId) return false
        if (accessRole != other.accessRole) return false
        if (collaboratorCount != other.collaboratorCount) return false
        if (title != other.title) return false
        if (titleStyle != other.titleStyle) return false
        if (content != other.content) return false
        if (contentStyle != other.contentStyle) return false
        if (tags != other.tags) return false
        if (backgroundColor != other.backgroundColor) return false
        if (isPinned != other.isPinned) return false
        if (archivedAt != other.archivedAt) return false
        if (deletedAt != other.deletedAt) return false
        if (reminder != other.reminder) return false
        if (serverVersion != other.serverVersion) return false
        if (syncState != other.syncState) return false
        if (updatedAtLocal != other.updatedAtLocal) return false
        if (isConflictCopy != other.isConflictCopy) return false
        if (crdtState != null) {
            if (other.crdtState == null) return false
            if (!crdtState.contentEquals(other.crdtState)) return false
        } else if (other.crdtState != null) {
            return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + userId.hashCode()
        result = 31 * result + ownerId.hashCode()
        result = 31 * result + accessRole.hashCode()
        result = 31 * result + collaboratorCount
        result = 31 * result + title.hashCode()
        result = 31 * result + titleStyle.hashCode()
        result = 31 * result + content.hashCode()
        result = 31 * result + contentStyle.hashCode()
        result = 31 * result + tags.hashCode()
        result = 31 * result + backgroundColor.hashCode()
        result = 31 * result + isPinned.hashCode()
        result = 31 * result + (archivedAt?.hashCode() ?: 0)
        result = 31 * result + (deletedAt?.hashCode() ?: 0)
        result = 31 * result + (reminder?.hashCode() ?: 0)
        result = 31 * result + (serverVersion?.hashCode() ?: 0)
        result = 31 * result + syncState.hashCode()
        result = 31 * result + updatedAtLocal.hashCode()
        result = 31 * result + isConflictCopy.hashCode()
        result = 31 * result + (crdtState?.contentHashCode() ?: 0)
        return result
    }
}
