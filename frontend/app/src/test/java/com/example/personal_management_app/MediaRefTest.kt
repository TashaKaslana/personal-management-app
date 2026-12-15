package com.example.personal_management_app

import com.example.personal_management_app.data.local.sync.SyncDomain
import com.example.personal_management_app.data.media.MediaRef
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.formatAudioDuration
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.saveNoteContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class MediaRefTest {

    @Test
    fun parseAndValidateMediaRefs() {
        val id = UUID.randomUUID().toString()
        val ref = MediaRef.toMediaRef(id)

        assertEquals("media://$id", ref)
        assertTrue(MediaRef.isMediaRef(ref))
        assertEquals(id, MediaRef.extractMediaId(ref))

        assertFalse(MediaRef.isMediaRef("https://lh3.googleusercontent.com/avatar.jpg"))
        assertFalse(MediaRef.isMediaRef("/data/user/0/app/files/note_1.jpg"))
        assertFalse(MediaRef.isMediaRef("media://not-a-uuid"))
        assertNull(MediaRef.extractMediaId(null))
    }

    @Test
    fun extractMediaIdsFromNote_collectsThemeAndInlineBlocksWithoutDuplicates() {
        val themeId = UUID.randomUUID().toString()
        val img1 = UUID.randomUUID().toString()
        val img2 = UUID.randomUUID().toString()
        val background = "image:media://$themeId"
        val contentJson = """
            {
              "version": 2,
              "blocks": [
                {"type": "Image", "id": "b1", "uri": "media://$img1"},
                {"type": "ModelBox", "id": "b2", "backgroundColor": "image:media://$themeId", "blocks": [
                  {"type": "Image", "id": "b3", "uri": "media://$img2"}
                ]}
              ]
            }
        """.trimIndent()

        val extracted = MediaRef.extractMediaIdsFromNote(background, contentJson)

        assertEquals(listOf(themeId, img1, img2), extracted)
    }

    @Test
    fun syncDomainPriority_placesMediaAfterNoteAndBeforeUser() {
        assertTrue(SyncDomain.NOTE.priority < SyncDomain.MEDIA.priority)
        assertTrue(SyncDomain.MEDIA.priority < SyncDomain.USER.priority)
    }

    @Test
    fun mimeAndExtensionRoundTrip() {
        assertEquals("jpg", MediaRef.extensionForMime("image/jpeg"))
        assertEquals("webp", MediaRef.extensionForMime("image/webp"))
        assertEquals("m4a", MediaRef.extensionForMime("audio/mp4"))
        assertEquals("audio/mp4", MediaRef.mimeForExtension("m4a"))
        assertEquals("image/png", MediaRef.mimeForExtension("png"))
    }

    @Test
    fun audioBlock_roundTripsThroughNoteContentJsonAndExtractsMediaId() {
        val audioId = UUID.randomUUID().toString()
        val ref = MediaRef.toMediaRef(audioId)
        val audio = NoteBlock.Audio(
            id = "aud1",
            uri = ref,
            durationMs = 65_000L,
            title = "Voice memo"
        )

        val encoded = saveNoteContent(listOf(audio))
        val decoded = loadNoteContent(encoded)

        assertEquals(listOf(audio), decoded)
        assertEquals(listOf(audioId), MediaRef.extractMediaIdsFromNote(null, encoded))
        assertEquals("1:05", formatAudioDuration(65_000L))
    }
}
