package com.example.personal_management_app.data.crdt

import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteHeading
import com.example.personal_management_app.ui.components.note.NoteInlineStyle
import com.example.personal_management_app.ui.components.note.NotePanelType
import com.example.personal_management_app.ui.components.note.NoteTextSpan
import org.automerge.SyncState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteCrdtDocumentTest {

    private val actorA = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
    private val actorB = byteArrayOf(16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1)

    @Test
    fun roundTripFidelityPreservesAllBlockTypesSpansAndStyles() {
        val originalBlocks = listOf(
            NoteBlock.Text(
                id = "t1",
                text = "Hello rich text world",
                heading = NoteHeading.H1,
                spans = listOf(
                    NoteTextSpan(0, 5, bold = true),
                    NoteTextSpan(6, 10, bold = true, italic = true),
                    NoteTextSpan(11, 15, underline = true)
                )
            ),
            NoteBlock.Checkbox(
                id = "c1",
                checked = true,
                label = "Finish Phase A CRDT",
                heading = NoteHeading.H2,
                spans = listOf(NoteTextSpan(0, 6, italic = true, underline = true))
            ),
            NoteBlock.Checkbox(
                id = "c2",
                checked = false,
                label = "Unchecked item"
            ),
            NoteBlock.Image(
                id = "img1",
                uri = "content://media/external/images/42"
            ),
            NoteBlock.ModelBox(
                id = "box1",
                title = "Outer Callout",
                titleHeading = NoteHeading.H1,
                titleSpans = listOf(NoteTextSpan(0, 5, bold = true)),
                type = NotePanelType.Callout,
                backgroundColor = "0xFFE2F6ED",
                blocks = listOf(
                    NoteBlock.Text(
                        id = "box1_t1",
                        text = "Nested paragraph\nwith newline",
                        spans = listOf(NoteTextSpan(0, 6, underline = true))
                    ),
                    NoteBlock.ModelBox(
                        id = "box2",
                        title = "Inner Inherit Panel",
                        type = NotePanelType.Inherit,
                        backgroundColor = null,
                        blocks = listOf(
                            NoteBlock.Checkbox(
                                id = "box2_c1",
                                checked = true,
                                label = "Deeply nested task"
                            )
                        )
                    )
                )
            )
        )
        val originalTitle = "Project Plan"
        val originalTitleSpans = listOf(NoteTextSpan(0, 7, bold = true, italic = true))
        val originalTitleStyle = NoteTextStyle(fontSize = 24f, bold = true, italic = false, underline = true)
        val originalContentStyle = NoteTextStyle(fontSize = 18f, bold = false, italic = true, underline = false)
        val originalBackground = "0xFFFFF8D6"

        val contentDoc = NoteContentDocument(
            version = 2,
            titleSpans = originalTitleSpans,
            blocks = originalBlocks
        )

        val savedBytes = NoteCrdtDocument.fromContentDocument(
            title = originalTitle,
            contentDocument = contentDoc,
            titleStyle = originalTitleStyle,
            contentStyle = originalContentStyle,
            backgroundColor = originalBackground,
            actorId = actorA
        ).use { doc ->
            val immediateProjection = doc.project()
            assertEquals(originalTitle, immediateProjection.title)
            assertEquals(contentDoc, immediateProjection.toContentDocument())
            assertEquals(originalTitleStyle, immediateProjection.titleStyle)
            assertEquals(originalContentStyle, immediateProjection.contentStyle)
            assertEquals(originalBackground, immediateProjection.backgroundColor)
            doc.save()
        }

        NoteCrdtDocument.load(savedBytes).use { reloaded ->
            val projection = reloaded.project()
            assertEquals(originalTitle, projection.title)
            assertEquals(originalTitleSpans, projection.titleSpans)
            assertEquals(originalBlocks, projection.blocks)
            assertEquals(contentDoc, projection.toContentDocument())
            assertEquals(originalTitleStyle, projection.titleStyle)
            assertEquals(originalContentStyle, projection.contentStyle)
            assertEquals(originalBackground, projection.backgroundColor)
        }
    }

    @Test
    fun concurrentSameBlockEditsAtDifferentIndicesConvergeByteIdentically() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Shared Note",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "Hello world"))
            ),
            actorId = actorA
        )

        val replicaA = base.fork(actorA)
        val replicaB = base.fork(actorB)
        base.close()

        replicaA.use { a ->
            replicaB.use { b ->
                val deltaA = a.applyTextDiff("b1", "Hello world", "Quick Hello world")
                val deltaB = b.applyTextDiff("b1", "Hello world", "Hello world!")

                assertNotNull(deltaA)
                assertNotNull(deltaB)

                val projA = a.applyRemoteDelta(deltaB!!)
                val projB = b.applyRemoteDelta(deltaA!!)

                val textA = (projA.blocks.single() as NoteBlock.Text).text
                val textB = (projB.blocks.single() as NoteBlock.Text).text

                assertEquals("Quick Hello world!", textA)
                assertEquals(textA, textB)
                assertConverged(a, b)
            }
        }
    }

    @Test
    fun concurrentSameBlockEditsAtOverlappingIndicesConvergeByteIdentically() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Overlap Test",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "The quick brown fox"))
            ),
            actorId = actorA
        )

        val replicaA = base.fork(actorA)
        val replicaB = base.fork(actorB)
        base.close()

        replicaA.use { a ->
            replicaB.use { b ->
                // User A replaces "quick" with "fast" (4..9)
                val deltaA = a.applyTextDiff("b1", "The quick brown fox", "The fast brown fox")
                // User B concurrently replaces "quick brown" with "clever red" (4..15)
                val deltaB = b.applyTextDiff("b1", "The quick brown fox", "The clever red fox")

                assertNotNull(deltaA)
                assertNotNull(deltaB)

                val projA = a.applyRemoteDelta(deltaB!!)
                val projB = b.applyRemoteDelta(deltaA!!)

                assertEquals(projA, projB)
                assertConverged(a, b)
            }
        }
    }

    @Test
    fun concurrentBoldMarkAndEarlierInsertionShiftMarkCleanly() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Rich Text Merge",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "Hello world"))
            ),
            actorId = actorA
        )

        val replicaA = base.fork(actorA)
        val replicaB = base.fork(actorB)
        base.close()

        replicaA.use { a ->
            replicaB.use { b ->
                // User A bolds "world" at [6, 11)
                val deltaA = a.applyInlineMark("b1", 6, 11, NoteInlineStyle.Bold, enabled = true)
                // Concurrently, User B inserts "beautiful " before "world" (at index 6)
                val deltaB = b.applyTextDiff("b1", "Hello world", "Hello beautiful world")

                assertNotNull(deltaA)
                assertNotNull(deltaB)

                val projA = a.applyRemoteDelta(deltaB!!)
                val projB = b.applyRemoteDelta(deltaA!!)

                assertEquals(projA, projB)
                assertConverged(a, b)

                val mergedBlock = projA.blocks.single() as NoteBlock.Text
                assertEquals("Hello beautiful world", mergedBlock.text)
                // "world" is now at [16, 21) and must remain bold; "beautiful " must not be bold
                assertEquals(
                    listOf(NoteTextSpan(start = 16, end = 21, bold = true)),
                    mergedBlock.spans
                )
            }
        }
    }

    @Test
    fun unmarkRemovesOnlyTargetedStyleSubrange() {
        NoteCrdtDocument.fromContentDocument(
            title = "Unmark Test",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(
                    NoteBlock.Text(
                        id = "b1",
                        text = "abcdefgh",
                        spans = listOf(NoteTextSpan(0, 8, bold = true, italic = true))
                    )
                )
            ),
            actorId = actorA
        ).use { doc ->
            val delta = doc.applyInlineMark("b1", 2, 6, NoteInlineStyle.Bold, enabled = false)
            assertNotNull(delta)

            val block = doc.project().blocks.single() as NoteBlock.Text
            assertEquals(
                listOf(
                    NoteTextSpan(0, 2, bold = true, italic = true),
                    NoteTextSpan(2, 6, bold = false, italic = true),
                    NoteTextSpan(6, 8, bold = true, italic = true)
                ),
                block.spans
            )
        }
    }

    @Test
    fun vietnameseTextAndRelativeCursorTrackRemoteInsertionsAccurately() {
        val initial = "Ghi chú tiếng Việt"
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Ghi chú",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = initial))
            ),
            actorId = actorA
        )

        val replicaA = base.fork(actorA)
        val replicaB = base.fork(actorB)
        base.close()

        replicaA.use { a ->
            replicaB.use { b ->
                val cursorBefore = a.makeBlockTextCursor("b1", 8) // start of "tiếng"
                assertNotNull(cursorBefore)

                val prefix = "Mới: "
                val deltaB = b.applyTextDiff("b1", initial, prefix + initial)
                assertNotNull(deltaB)

                val projA = a.applyRemoteDelta(deltaB!!)
                val mergedText = (projA.blocks.single() as NoteBlock.Text).text
                assertEquals("Mới: Ghi chú tiếng Việt", mergedText)

                val resolvedIndex = a.lookupBlockTextCursorIndex("b1", cursorBefore!!)
                assertEquals(8 + prefix.length, resolvedIndex)
                assertEquals("tiếng", mergedText.substring(resolvedIndex!!, resolvedIndex + 5))
            }
        }
    }

    @Test
    fun structuralBlockOpsAndNestedModelBoxEditsSyncAcrossReplicas() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Struct Test",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(
                    NoteBlock.Text(id = "t1", text = "First"),
                    NoteBlock.ModelBox(
                        id = "m1",
                        title = "Panel",
                        blocks = listOf(
                            NoteBlock.Text(id = "mt1", text = "Inside")
                        )
                    )
                )
            ),
            actorId = actorA
        )

        val replicaA = base.fork(actorA)
        val replicaB = base.fork(actorB)
        base.close()

        replicaA.use { a ->
            replicaB.use { b ->
                val d1 = a.upsertBlock(
                    NoteBlock.Checkbox(id = "c1", checked = false, label = "New task"),
                    parentModelBoxId = "m1"
                )!!
                val d2 = a.updateCheckboxChecked("c1", true)!!
                val d3 = a.applyTextDiff("mt1", "Inside", "Inside edited")!!
                val d4 = a.reorderBlocks(listOf("m1", "t1"))!!

                b.applyRemoteDelta(d1)
                b.applyRemoteDelta(d2)
                b.applyRemoteDelta(d3)
                val projB = b.applyRemoteDelta(d4)

                assertEquals(listOf("m1", "t1"), projB.blocks.map { it.id })
                val box = projB.blocks.first() as NoteBlock.ModelBox
                assertEquals(2, box.blocks.size)
                assertEquals("Inside edited", (box.blocks[0] as NoteBlock.Text).text)
                assertEquals(true, (box.blocks[1] as NoteBlock.Checkbox).checked)

                val d5 = a.deleteBlock("t1")!!
                val afterDelete = b.applyRemoteDelta(d5)
                assertEquals(listOf("m1"), afterDelete.blocks.map { it.id })
                assertArrayEquals(a.save(), b.save())
            }
        }
    }

    @Test
    fun syncStateProtocolConvergesTwoDivergentReplicas() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Sync Protocol",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = "Base content"))
            ),
            actorId = actorA
        )

        val replicaA = base.fork(actorA)
        val replicaB = base.fork(actorB)
        base.close()

        replicaA.use { a ->
            replicaB.use { b ->
                a.applyTitleDiff("Sync Protocol", "Sync Protocol (A)")
                a.applyTextDiff("b1", "Base content", "Base content + A")
                b.applyTextDiff("b1", "Base content", "B + Base content")
                b.updateBackgroundColor("0xFFE3F2FD")

                val syncA = SyncState()
                val syncB = SyncState()
                try {
                    repeat(10) {
                        val msgFromA = a.generateSyncMessage(syncA)
                        if (msgFromA != null) {
                            b.receiveSyncMessage(syncB, msgFromA)
                        }
                        val msgFromB = b.generateSyncMessage(syncB)
                        if (msgFromB != null) {
                            a.receiveSyncMessage(syncA, msgFromB)
                        }
                    }
                    assertConverged(a, b)
                    assertEquals("Sync Protocol (A)", a.project().title)
                    assertEquals("0xFFE3F2FD", a.project().backgroundColor)
                    assertEquals("B + Base content + A", (a.project().blocks.single() as NoteBlock.Text).text)
                } finally {
                    syncA.free()
                    syncB.free()
                }
            }
        }
    }

    @Test
    fun computeTextDiffHandlesNoOpInsertDeleteAndReplace() {
        assertNull(computeTextDiff("same", "same"))
        assertEquals(TextDiff(0, 0, "Hi "), computeTextDiff("world", "Hi world"))
        assertEquals(TextDiff(5, 0, "!"), computeTextDiff("Hello", "Hello!"))
        assertEquals(TextDiff(4, 1, ""), computeTextDiff("Hello", "Hell"))
        assertEquals(TextDiff(4, 5, "fast"), computeTextDiff("The quick fox", "The fast fox"))
    }

    @Test
    fun binarySizeBenchmarkForTypicalNoteIsUnder10Kb() {
        val blocks = buildList {
            for (i in 1..8) {
                add(
                    NoteBlock.Text(
                        id = "t$i",
                        text = "Paragraph $i: Automerge CRDT stores character-level text edits and rich-text spans compactly for offline-first personal notes.",
                        heading = if (i == 1) NoteHeading.H1 else NoteHeading.Normal,
                        spans = listOf(NoteTextSpan(0, 11, bold = true))
                    )
                )
            }
            for (i in 1..5) {
                add(
                    NoteBlock.Checkbox(
                        id = "c$i",
                        checked = i % 2 == 0,
                        label = "Checklist task item #$i with details"
                    )
                )
            }
            add(NoteBlock.Image(id = "img1", uri = "content://media/external/images/101"))
            add(
                NoteBlock.ModelBox(
                    id = "box1",
                    title = "Summary Callout",
                    type = NotePanelType.Callout,
                    backgroundColor = "0xFFE2F6ED",
                    blocks = listOf(
                        NoteBlock.Text(id = "bt1", text = "Key takeaway one."),
                        NoteBlock.Text(id = "bt2", text = "Key takeaway two."),
                        NoteBlock.Checkbox(id = "bc1", checked = true, label = "Reviewed")
                    )
                )
            )
        }

        NoteCrdtDocument.fromContentDocument(
            title = "Weekly Architecture Meeting Notes",
            contentDocument = NoteContentDocument(
                version = 2,
                titleSpans = listOf(NoteTextSpan(0, 6, bold = true)),
                blocks = blocks
            ),
            actorId = actorA
        ).use { doc ->
            // Simulate 50 incremental character-by-character typing edits on block t1
            var currentText = (doc.project().blocks.first() as NoteBlock.Text).text
            val typed = " Adding live collaborative notes during the sync."
            var maxDeltaBytes = 0
            for (ch in typed) {
                val nextText = currentText + ch
                val delta = doc.applyTextDiff("t1", currentText, nextText)
                assertNotNull(delta)
                if (delta!!.size > maxDeltaBytes) {
                    maxDeltaBytes = delta.size
                }
                currentText = nextText
            }

            val savedBytes = doc.save()
            println("Phase A benchmark: savedSize=${savedBytes.size} bytes, maxSingleCharDelta=$maxDeltaBytes bytes")

            assertTrue(
                "Expected typical note saved CRDT state < 10 KB, but was ${savedBytes.size} bytes",
                savedBytes.size < 10 * 1024
            )
            assertTrue(
                "Expected single-char incremental delta < 500 bytes, but was $maxDeltaBytes bytes",
                maxDeltaBytes < 500
            )
        }
    }

    private fun assertConverged(a: NoteCrdtDocument, b: NoteCrdtDocument) {
        assertEquals(a.project(), b.project())
        assertArrayEquals(a.getHeads(), b.getHeads())
        assertTrue(a.encodeChangesSince(b.getHeads()).isEmpty())
        assertTrue(b.encodeChangesSince(a.getHeads()).isEmpty())
        NoteCrdtDocument.load(a.save()).use { reloadedA ->
            NoteCrdtDocument.load(b.save()).use { reloadedB ->
                assertEquals(reloadedA.project(), reloadedB.project())
                assertArrayEquals(reloadedA.getHeads(), reloadedB.getHeads())
            }
        }
    }
}
