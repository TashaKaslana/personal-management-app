package com.example.personal_management_app.dtos

import com.example.personal_management_app.data.entities.NoteReminder

data class NoteEditDto(
    val id: String,
    val ownerId: String = "",
    val accessRole: String = "OWNER",
    val collaboratorCount: Int = 0,
    val title: String,
    val titleStyle: NoteTextStyle,
    val content: String,
    val contentStyle: NoteTextStyle,
    val tags: List<String> = emptyList(),
    val backgroundColor: String = "white",
    val isPinned: Boolean = false,
    val archivedAt: Long? = null,
    val reminder: NoteReminder? = null,
    val deletedAt: Long? = null
) {
    val isOwner: Boolean get() = accessRole.equals("OWNER", ignoreCase = true)
    val isViewer: Boolean get() = accessRole.equals("VIEWER", ignoreCase = true)
    val isShared: Boolean get() = collaboratorCount > 0 || !isOwner
}