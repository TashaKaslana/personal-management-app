package com.example.personal_management_app

import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.sync.NoteConflictResolver
import com.example.personal_management_app.dtos.NoteTextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteConflictResolverTest {

    private fun sampleNote(
        id: String = "note-1",
        title: String = "Meeting notes",
        content: String = "Discuss roadmap",
        tags: List<String> = listOf("Work", "Q3"),
        isPinned: Boolean = false,
        serverVersion: Long? = 2L
    ) = NoteEntity(
        id = id,
        userId = "user-1",
        title = title,
        titleStyle = NoteTextStyle(fontSize = 24f, bold = true),
        content = content,
        contentStyle = NoteTextStyle(fontSize = 16f),
        tags = tags,
        backgroundColor = "0xFFFFF8D6",
        isPinned = isPinned,
        serverVersion = serverVersion,
        syncState = SyncState.PENDING_UPDATE
    )

    @Test
    fun hasSameContent_ignoresMetadataAndPerUserTags() {
        val local = sampleNote(tags = listOf("Work", "Q3"), isPinned = false, serverVersion = 2L)
        val remote = sampleNote(tags = listOf("Personal"), isPinned = true, serverVersion = 3L)

        assertTrue(NoteConflictResolver.hasSameContent(local, remote))
    }

    @Test
    fun hasSameContent_detectsTitleOrBodyDifference() {
        val local = sampleNote(content = "Local offline edit")
        val remote = sampleNote(content = "Collaborator edit")

        assertFalse(NoteConflictResolver.hasSameContent(local, remote))
    }

    @Test
    fun buildConflictCopy_setsPendingCreateAndSuffixWithoutDuplication() {
        val local = sampleNote(title = "Meeting notes")
        val copy = NoteConflictResolver.buildConflictCopy(local, userId = "user-1", newId = "copy-1", now = 1000L)

        assertEquals("copy-1", copy.id)
        assertEquals("Meeting notes (Conflict Copy)", copy.title)
        assertNull(copy.serverVersion)
        assertEquals(SyncState.PENDING_CREATE, copy.syncState)
        assertTrue(copy.isConflictCopy)

        val secondCopy = NoteConflictResolver.buildConflictCopy(copy, userId = "user-1", newId = "copy-2", now = 2000L)
        assertEquals("Meeting notes (Conflict Copy)", secondCopy.title)
    }

    @Test
    fun buildRescuedCopy_createsPersonalPendingCreateNote() {
        val local = sampleNote(id = "shared-1", title = "Shared doc").copy(deletedAt = 999L)
        val rescued = NoteConflictResolver.buildRescuedCopy(local, userId = "user-2", newId = "personal-1", now = 1234L)

        assertEquals("personal-1", rescued.id)
        assertEquals("user-2", rescued.userId)
        assertNull(rescued.serverVersion)
        assertNull(rescued.deletedAt)
        assertEquals(SyncState.PENDING_CREATE, rescued.syncState)
        assertFalse(rescued.isConflictCopy)
    }
}
