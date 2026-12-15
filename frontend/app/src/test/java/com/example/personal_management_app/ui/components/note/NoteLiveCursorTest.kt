package com.example.personal_management_app.ui.components.note

import com.example.personal_management_app.data.realtime.CollaboratorPresence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteLiveCursorTest {

    @Test
    fun remoteCursorsForMatchesTargetAndBlockId() {
        val collaborators = listOf(
            CollaboratorPresence(
                userId = "u1",
                displayName = "Alice",
                role = "EDITOR",
                focusedBlockId = "note-1",
                isTyping = true,
                focusTarget = "Title",
                selectionStart = 2,
                selectionEnd = 5
            ),
            CollaboratorPresence(
                userId = "u2",
                displayName = "Bob",
                role = "OWNER",
                focusedBlockId = "block-a",
                isTyping = false,
                focusTarget = "Text",
                selectionStart = 10,
                selectionEnd = 4 // inverted range should normalize
            ),
            CollaboratorPresence(
                userId = "u3",
                displayName = "Viewer",
                role = "VIEWER",
                focusedBlockId = "block-a",
                isTyping = false,
                focusTarget = "Text",
                selectionStart = 1,
                selectionEnd = 1
            )
        )

        val titleCursors = collaborators.remoteCursorsFor(NoteStyleTarget.Title, "note-1")
        assertEquals(1, titleCursors.size)
        assertEquals("Alice", titleCursors[0].displayName)
        assertEquals(2, titleCursors[0].selectionStart)
        assertEquals(5, titleCursors[0].selectionEnd)
        assertTrue(titleCursors[0].isTyping)

        val textCursors = collaborators.remoteCursorsFor(NoteStyleTarget.Text, "block-a")
        assertEquals(1, textCursors.size)
        assertEquals("Bob", textCursors[0].displayName)
        assertEquals(4, textCursors[0].selectionStart)
        assertEquals(10, textCursors[0].selectionEnd)

        val otherBlockCursors = collaborators.remoteCursorsFor(NoteStyleTarget.Text, "block-b")
        assertTrue(otherBlockCursors.isEmpty())
    }

    @Test
    fun remoteCursorsForSupportsLegacyPresenceWithoutFocusTarget() {
        val legacy = listOf(
            CollaboratorPresence(
                userId = "u-legacy",
                displayName = "Legacy",
                role = "EDITOR",
                focusedBlockId = "block-9",
                isTyping = true
            )
        )

        val cursors = legacy.remoteCursorsFor(NoteStyleTarget.Text, "block-9")
        assertEquals(1, cursors.size)
        assertEquals("Legacy", cursors[0].displayName)
        assertEquals(Int.MAX_VALUE, cursors[0].selectionStart)
        assertEquals(Int.MAX_VALUE, cursors[0].selectionEnd)

        // Legacy payload should not falsely attach to Title
        assertTrue(legacy.remoteCursorsFor(NoteStyleTarget.Title, "block-9").isEmpty())
    }

    @Test
    fun collaboratorCursorColorIsDeterministic() {
        val c1 = collaboratorCursorColor("user-abc")
        val c2 = collaboratorCursorColor("user-abc")
        assertEquals(c1, c2)
        // Also ensure empty / negative hashCode strings never throw
        collaboratorCursorColor("")
        collaboratorCursorColor("polygenelubricants") // known Int.MIN_VALUE hashCode in Java
    }
}
