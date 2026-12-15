package com.example.personal_management_app

import com.example.personal_management_app.data.crdt.NoteCrdtDocument
import com.example.personal_management_app.ui.components.note.DEFAULT_PANEL_NAME
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.checkboxProgress
import com.example.personal_management_app.ui.components.note.deepCopyForDuplicate
import com.example.personal_management_app.ui.components.note.extractPinnedPanels
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.saveNoteContent
import com.example.personal_management_app.ui.screen.reminder.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotePanelActionBarTest {

    @Test
    fun modelBoxRoundTripsSharedPanelFields() {
        val panel = NoteBlock.ModelBox(
            id = "p1",
            name = "Sprint Goals",
            title = "Q4",
            showBorder = false,
            pinned = true,
            showProgress = true,
            blocks = listOf(
                NoteBlock.Checkbox(id = "c1", checked = true, label = "Ship live cursor"),
                NoteBlock.Checkbox(id = "c2", checked = false, label = "Ship panel bar")
            )
        )

        val saved = saveNoteContent(listOf(panel))
        val loaded = loadNoteContent(saved)
        assertEquals(1, loaded.size)
        val restored = loaded.first() as NoteBlock.ModelBox
        assertEquals("Sprint Goals", restored.name)
        assertFalse(restored.showBorder)
        assertTrue(restored.pinned)
        assertTrue(restored.showProgress)
    }

    @Test
    fun legacyModelBoxJsonDeserializesWithSafeDefaults() {
        val legacyJson = """
            {
              "version": 2,
              "titleSpans": [],
              "blocks": [
                {
                  "type": "ModelBox",
                  "id": "legacy-1",
                  "title": "Old Title",
                  "panelType": "Inherit",
                  "blocks": []
                }
              ]
            }
        """.trimIndent()

        val loaded = loadNoteContent(legacyJson)
        val panel = loaded.first() as NoteBlock.ModelBox
        assertEquals(DEFAULT_PANEL_NAME, panel.name)
        assertTrue(panel.showBorder)
        assertFalse(panel.pinned)
        assertFalse(panel.showProgress)
    }

    @Test
    fun checkboxProgressCountsNestedCheckboxesRecursively() {
        val empty = NoteBlock.ModelBox(id = "empty", blocks = emptyList())
        assertEquals(0 to 0, empty.checkboxProgress())

        val nested = NoteBlock.ModelBox(
            id = "outer",
            blocks = listOf(
                NoteBlock.Checkbox(id = "c1", checked = true, label = "Done 1"),
                NoteBlock.Checkbox(id = "c2", checked = false, label = "Todo 1"),
                NoteBlock.ModelBox(
                    id = "inner",
                    blocks = listOf(
                        NoteBlock.Checkbox(id = "c3", checked = true, label = "Done 2"),
                        NoteBlock.Checkbox(id = "c4", checked = true, label = "Done 3")
                    )
                )
            )
        )
        assertEquals(3 to 4, nested.checkboxProgress())
    }

    @Test
    fun duplicatePanelGeneratesFreshIdsAndResetsPin() {
        val original = NoteBlock.ModelBox(
            id = "p1",
            name = "Checklist",
            pinned = true,
            showProgress = true,
            showBorder = false,
            blocks = listOf(
                NoteBlock.Text(id = "t1", text = "Hello"),
                NoteBlock.ModelBox(
                    id = "p2",
                    name = "Inner",
                    pinned = true,
                    blocks = listOf(NoteBlock.Checkbox(id = "c1", checked = true, label = "Item"))
                )
            )
        )

        val copy = original.deepCopyForDuplicate()
        assertNotEquals(original.id, copy.id)
        assertEquals("Checklist (Bản sao)", copy.name)
        assertFalse(copy.pinned)
        assertTrue(copy.showProgress)
        assertFalse(copy.showBorder)
        assertNotEquals("t1", copy.blocks[0].id)
        val innerCopy = copy.blocks[1] as NoteBlock.ModelBox
        assertNotEquals("p2", innerCopy.id)
        assertFalse(innerCopy.pinned)
        assertNotEquals("c1", innerCopy.blocks[0].id)
    }

    @Test
    fun crdtMutationsSyncPanelMetadataAcrossReplicas() {
        val initialDoc = NoteContentDocument(
            version = 2,
            blocks = listOf(NoteBlock.ModelBox(id = "p1", name = "Panel 1"))
        )
        NoteCrdtDocument.fromContentDocument("Note", initialDoc).use { docA ->
            docA.fork().use { docB ->
                // Blank name must be rejected
                assertNull(docA.updatePanelName("p1", "   "))

                val d1 = docA.updatePanelName("p1", "Roadmap")!!
                val d2 = docA.updatePanelPinned("p1", true)!!
                val d3 = docA.updatePanelShowProgress("p1", true)!!
                val d4 = docA.updatePanelShowBorder("p1", false)!!

                docB.applyRemoteDelta(d1)
                docB.applyRemoteDelta(d2)
                docB.applyRemoteDelta(d3)
                val projected = docB.applyRemoteDelta(d4)

                val syncedPanel = projected.blocks.extractPinnedPanels().single()
                assertEquals("Roadmap", syncedPanel.name)
                assertTrue(syncedPanel.pinned)
                assertTrue(syncedPanel.showProgress)
                assertFalse(syncedPanel.showBorder)
            }
        }
    }

    @Test
    fun panelAlarmIdRoundTripsAndIgnoresNoteIds() {
        val alarmId = ReminderScheduler.panelAlarmId("note-123", "panel-abc")
        assertEquals("note-123" to "panel-abc", ReminderScheduler.parsePanelAlarmId(alarmId))
        assertNull(ReminderScheduler.parsePanelAlarmId("note-123"))
    }
}
