package com.example.personal_management_app.data.entities

import androidx.room.Entity
import androidx.room.Index

/**
 * Per-user metadata for a specific panel ([NoteBlock.ModelBox]) inside a note.
 * Keeps personal panel tags and panel-scoped reminders isolated per user so they
 * never leak into the shared Automerge CRDT document.
 */
@Entity(
    tableName = "panel_user_meta",
    primaryKeys = ["userId", "noteId", "panelId"],
    indices = [
        Index(value = ["userId", "noteId"]),
        Index(value = ["userId"])
    ]
)
data class PanelUserMetaEntity(
    val userId: String,
    val noteId: String,
    val panelId: String,
    val tags: List<String> = emptyList(),
    val reminder: NoteReminder? = null,
    val updatedAt: Long = System.currentTimeMillis()
)
