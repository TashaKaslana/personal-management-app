package com.example.personal_management_app.data.crdt

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteCaret
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteInlineStyle
import com.example.personal_management_app.ui.components.note.NotePanelType
import com.example.personal_management_app.ui.components.note.NoteStyleTarget
import com.example.personal_management_app.ui.components.note.NoteTextSpan
import com.example.personal_management_app.ui.components.note.reconcileExternalTextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteCrdtEditorEngineTest {

    private val actorA = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
    private val actorB = byteArrayOf(16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1)

    @Test
    fun vietnameseImeCompositionBuffersRemoteDeltaAndShiftsCaretOnCommit() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Ghi chú",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "Ghi chú "))
            ),
            actorId = actorA
        )
        val docA = base.fork(actorA)
        val docB = base.fork(actorB)
        base.close()

        NoteCrdtEditorEngine(docA).use { engineA ->
            docB.use { b ->
                // User A starts composing Vietnamese "tiếng" at index 8
                val composingCaret = NoteCaret(NoteStyleTarget.Text, "b1", 8, 8)
                assertNull(engineA.setComposing(true, composingCaret))
                assertTrue(engineA.composing)

                // While User A is composing, User B inserts "Mới: " at index 0
                val deltaB = b.applyTextDiff("b1", "Ghi chú ", "Mới: Ghi chú ")!!
                val duringComposition = engineA.receiveRemoteDelta(deltaB, composingCaret)
                assertNull("Remote delta must be buffered while IME is composing", duringComposition)
                assertTrue(engineA.hasPendingRemoteDeltas)

                // User A finishes composing "tiếng" and commits it
                engineA.applyTextDiff("b1", "Ghi chú ", "Ghi chú tiếng")
                val committedCaret = NoteCaret(NoteStyleTarget.Text, "b1", 13, 13)
                val flushed = engineA.setComposing(false, committedCaret)

                assertNotNull(flushed)
                assertFalse(engineA.hasPendingRemoteDeltas)
                val mergedText = (flushed!!.projection.blocks.single() as NoteBlock.Text).text
                assertEquals("Mới: Ghi chú tiếng", mergedText)

                val override = flushed.caretOverride
                assertNotNull(override)
                assertEquals(NoteStyleTarget.Text, override!!.target)
                assertEquals("b1", override.blockId)
                assertEquals(18, override.start)
                assertEquals(18, override.end)
            }
        }
    }

    @Test
    fun relativeCursorAtEndShiftsOnRemotePrependAndStaysPutOnRemoteAppend() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Caret Test",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "Hello"))
            ),
            actorId = actorA
        )
        val docA = base.fork(actorA)
        val docB = base.fork(actorB)
        base.close()

        NoteCrdtEditorEngine(docA).use { engineA ->
            docB.use { b ->
                // Caret sits at very end of "Hello" (index 5)
                val endCaret = NoteCaret(NoteStyleTarget.Text, "b1", 5, 5)
                val prependDelta = b.applyTextDiff("b1", "Hello", "Hi Hello")!!
                val afterPrepend = engineA.receiveRemoteDelta(prependDelta, endCaret)!!
                assertEquals("Hi Hello", (afterPrepend.projection.blocks.single() as NoteBlock.Text).text)
                assertEquals(8, afterPrepend.caretOverride!!.start)
                assertEquals(8, afterPrepend.caretOverride.end)

                // Now caret is at 8 (right after "Hi Hello"); remote appends " world" after index 8
                val updatedCaret = NoteCaret(NoteStyleTarget.Text, "b1", 8, 8)
                val appendDelta = b.applyTextDiff("b1", "Hi Hello", "Hi Hello world")!!
                val afterAppend = engineA.receiveRemoteDelta(appendDelta, updatedCaret)!!
                assertEquals("Hi Hello world", (afterAppend.projection.blocks.single() as NoteBlock.Text).text)
                assertEquals(8, afterAppend.caretOverride!!.start)
                assertEquals(8, afterAppend.caretOverride.end)
            }
        }
    }

    @Test
    fun selectionRangeTracksRemoteInsertionBeforeSelection() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Selection Test",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "Hello world"))
            ),
            actorId = actorA
        )
        val docA = base.fork(actorA)
        val docB = base.fork(actorB)
        base.close()

        NoteCrdtEditorEngine(docA).use { engineA ->
            docB.use { b ->
                // User A selects "world" [6, 11)
                val selectionCaret = NoteCaret(NoteStyleTarget.Text, "b1", 6, 11)
                val deltaB = b.applyTextDiff("b1", "Hello world", "Hello beautiful world")!!
                val res = engineA.receiveRemoteDelta(deltaB, selectionCaret)!!

                val merged = (res.projection.blocks.single() as NoteBlock.Text).text
                assertEquals("Hello beautiful world", merged)
                assertEquals(16, res.caretOverride!!.start)
                assertEquals(21, res.caretOverride.end)
                assertEquals("world", merged.substring(res.caretOverride.start, res.caretOverride.end))
            }
        }
    }

    @Test
    fun clearInlineMarksAndPanelMutationsUpdateProjectionCleanly() {
        val doc = NoteCrdtDocument.fromContentDocument(
            title = "Styled Title",
            contentDocument = NoteContentDocument(
                version = 2,
                titleSpans = listOf(NoteTextSpan(0, 6, bold = true, italic = true, underline = true)),
                blocks = listOf(
                    NoteBlock.Text(
                        id = "t1",
                        text = "abcdefgh",
                        spans = listOf(NoteTextSpan(0, 8, bold = true, italic = true))
                    ),
                    NoteBlock.ModelBox(
                        id = "m1",
                        title = "Box",
                        type = NotePanelType.Inherit,
                        backgroundColor = null
                    )
                )
            ),
            actorId = actorA
        )

        NoteCrdtEditorEngine(doc).use { engine ->
            val afterTitleClear = engine.clearTitleInlineMarks(0, 6).projection
            assertTrue(afterTitleClear.titleSpans.isEmpty())

            val afterBlockPartialClear = engine.clearInlineMarks("t1", 2, 6).projection
            val t1 = afterBlockPartialClear.blocks.first() as NoteBlock.Text
            assertEquals(
                listOf(
                    NoteTextSpan(0, 2, bold = true, italic = true),
                    NoteTextSpan(6, 8, bold = true, italic = true)
                ),
                t1.spans
            )

            val afterPanelType = engine.updatePanelType("m1", NotePanelType.Callout).projection
            val m1AfterType = afterPanelType.blocks[1] as NoteBlock.ModelBox
            assertEquals(NotePanelType.Callout, m1AfterType.type)

            val afterPanelBg = engine.updatePanelBackground("m1", "0xFFE2F6ED").projection
            val m1AfterBg = afterPanelBg.blocks[1] as NoteBlock.ModelBox
            assertEquals("0xFFE2F6ED", m1AfterBg.backgroundColor)

            val afterReplace = engine.replaceAllBlocks(
                listOf(NoteBlock.Checkbox(id = "c1", checked = false, label = "Converted"))
            ).projection
            assertEquals(1, afterReplace.blocks.size)
            assertEquals("c1", afterReplace.blocks.single().id)
        }
    }

    @Test
    fun reconcileExternalTextFieldValueProtectsActiveCompositionAndAppliesOverride() {
        val composingValue = TextFieldValue(
            text = "Ghi chú tiên",
            selection = TextRange(12),
            composition = TextRange(8, 12)
        )
        val guarded = reconcileExternalTextFieldValue(
            current = composingValue,
            externalText = "Mới: Ghi chú tiên",
            selectionOverride = TextRange(17)
        )
        assertSame("Must not overwrite TextFieldValue during IME composition", composingValue, guarded)

        val idleValue = TextFieldValue(
            text = "Ghi chú tiếng",
            selection = TextRange(13),
            composition = null
        )
        val updated = reconcileExternalTextFieldValue(
            current = idleValue,
            externalText = "Mới: Ghi chú tiếng",
            selectionOverride = TextRange(18, 18)
        )
        assertEquals("Mới: Ghi chú tiếng", updated.text)
        assertEquals(TextRange(18, 18), updated.selection)
        assertNull(updated.composition)
    }

    @Test
    fun noteEntityEqualsAndHashCodeCompareCrdtStateByContent() {
        val style = NoteTextStyle()
        val e1 = NoteEntity(
            id = "n1",
            title = "T",
            titleStyle = style,
            content = "",
            contentStyle = style,
            backgroundColor = "white",
            updatedAtLocal = 100L,
            crdtState = byteArrayOf(1, 2, 3)
        )
        val e2 = e1.copy(crdtState = byteArrayOf(1, 2, 3))
        val e3 = e1.copy(crdtState = byteArrayOf(1, 2, 4))

        assertEquals(e1, e2)
        assertEquals(e1.hashCode(), e2.hashCode())
        assertNotEquals(e1, e3)
    }
}
