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
    val isConflictCopy: Boolean = false
)
