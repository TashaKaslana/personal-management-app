package com.example.personal_management_app.data.realtime

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CollaboratorPresenceTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun collaboratorPresenceRoundTripsAvatarUrl() {
        val original = CollaboratorPresence(
            userId = "user-1",
            displayName = "Alice",
            role = "EDITOR",
            avatarUrl = "media://11111111-1111-1111-1111-111111111111",
            focusedBlockId = "block-1",
            isTyping = true
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<CollaboratorPresence>(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun collaboratorPresenceDefaultsMissingAvatarUrlToNull() {
        val legacyJson = """
            {
              "userId": "user-2",
              "displayName": "Bob",
              "role": "VIEWER",
              "focusedBlockId": null,
              "isTyping": false
            }
        """.trimIndent()

        val decoded = json.decodeFromString<CollaboratorPresence>(legacyJson)

        assertEquals("user-2", decoded.userId)
        assertEquals("Bob", decoded.displayName)
        assertNull(decoded.avatarUrl)
        assertNull(decoded.focusTarget)
        assertNull(decoded.selectionStart)
        assertNull(decoded.selectionEnd)
    }

    @Test
    fun collaboratorPresenceRoundTripsLiveCursorFields() {
        val original = CollaboratorPresence(
            userId = "user-3",
            displayName = "Carol",
            role = "EDITOR",
            focusedBlockId = "block-42",
            isTyping = true,
            focusTarget = "Text",
            selectionStart = 4,
            selectionEnd = 12
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<CollaboratorPresence>(encoded)

        assertEquals(original, decoded)
    }
}
