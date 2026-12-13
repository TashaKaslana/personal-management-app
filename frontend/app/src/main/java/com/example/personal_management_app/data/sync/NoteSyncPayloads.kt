package com.example.personal_management_app.data.sync

import com.example.personal_management_app.data.entities.NoteReminder
import kotlinx.serialization.Serializable

@Serializable
data class PinPayload(
    val pinned: Boolean
)

@Serializable
data class ArchivePayload(
    val archived: Boolean
)

@Serializable
data class ReminderPayload(
    val reminder: NoteReminder? = null
)

@Serializable
data class BaseNoteSnapshotPayload(
    val title: String,
    val content: String,
    val backgroundColor: String
)
