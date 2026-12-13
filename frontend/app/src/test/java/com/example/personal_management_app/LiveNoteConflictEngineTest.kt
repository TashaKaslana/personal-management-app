package com.example.personal_management_app

import com.example.personal_management_app.data.realtime.LiveMergeOutcome
import com.example.personal_management_app.data.realtime.LiveNoteConflictEngine
import com.example.personal_management_app.data.realtime.LiveNoteOp
import com.example.personal_management_app.data.realtime.NoteSnapshot
import com.example.personal_management_app.data.realtime.ThreeWayMergeResult
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.saveNoteContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveNoteConflictEngineTest {

    private fun docOf(vararg blocks: NoteBlock): String = saveNoteContent(blocks.toList())

    private fun snapshot(
        title: String = "Shared Note",
        blocks: List<NoteBlock>,
        bg: String = "0xFFFFF8D6",
        version: Long = 5L
    ) = NoteSnapshot(
        title = title,
        contentJson = saveNoteContent(blocks),
        backgroundColor = bg,
        version = version
    )

    @Test
    fun mergeLiveOp_preservesBothEditsWhenDifferentBlocksEdited() {
        val base = snapshot(
            blocks = listOf(
                NoteBlock.Text("b1", "Original 1"),
                NoteBlock.Text("b2", "Original 2")
            ),
            version = 5L
        )
        val local = snapshot(
            blocks = listOf(
                NoteBlock.Text("b1", "User A edit 1"),
                NoteBlock.Text("b2", "Original 2")
            ),
            version = 5L
        )
        val remoteOp = LiveNoteOp(
            opType = "op.sync",
            baseVersion = 5L,
            liveSeq = 2L,
            clientId = "user-B",
            title = "Shared Note",
            contentJson = docOf(
                NoteBlock.Text("b1", "Original 1"),
                NoteBlock.Text("b2", "User B edit 2")
            ),
            backgroundColor = "0xFFFFF8D6"
        )

        val outcome = LiveNoteConflictEngine.mergeLiveOp(
            base = base,
            local = local,
            remoteOp = remoteOp,
            myClientId = "user-A",
            localLiveSeq = 1L
        )

        assertTrue(outcome is LiveMergeOutcome.Applied)
        val applied = outcome as LiveMergeOutcome.Applied
        assertNull(applied.conflictNotice)
        val mergedBlocks = loadNoteContent(applied.merged.contentJson)
        assertEquals(2, mergedBlocks.size)
        assertEquals("User A edit 1", (mergedBlocks[0] as NoteBlock.Text).text)
        assertEquals("User B edit 2", (mergedBlocks[1] as NoteBlock.Text).text)
    }

    @Test
    fun mergeLiveOp_ignoresStaleOpFromOlderVersion() {
        val base = snapshot(blocks = listOf(NoteBlock.Text("b1", "v6")), version = 6L)
        val op = LiveNoteOp(
            opType = "op.sync",
            baseVersion = 5L,
            liveSeq = 99L,
            clientId = "user-B",
            contentJson = docOf(NoteBlock.Text("b1", "stale v5"))
        )

        val outcome = LiveNoteConflictEngine.mergeLiveOp(base, base, op, "user-A", 1L)
        assertEquals(LiveMergeOutcome.IgnoredStale, outcome)
    }

    @Test
    fun mergeLiveOp_requestsRebaseWhenRemoteAhead() {
        val base = snapshot(blocks = listOf(NoteBlock.Text("b1", "v5")), version = 5L)
        val op = LiveNoteOp(
            opType = "op.sync",
            baseVersion = 7L,
            liveSeq = 1L,
            clientId = "user-B",
            contentJson = docOf(NoteBlock.Text("b1", "v7"))
        )

        val outcome = LiveNoteConflictEngine.mergeLiveOp(base, base, op, "user-A", 1L)
        assertEquals(LiveMergeOutcome.NeedsRebase(7L), outcome)
    }

    @Test
    fun mergeLiveOp_resolvesSameBlockConflictDeterministicallyByLamportClock() {
        val base = snapshot(blocks = listOf(NoteBlock.Text("b1", "base")), version = 5L)
        val local = snapshot(blocks = listOf(NoteBlock.Text("b1", "local edit")), version = 5L)
        val remoteOp = LiveNoteOp(
            opType = "op.sync",
            baseVersion = 5L,
            liveSeq = 5L,
            clientId = "user-B",
            contentJson = docOf(NoteBlock.Text("b1", "remote edit"))
        )

        val outcome = LiveNoteConflictEngine.mergeLiveOp(base, local, remoteOp, "user-A", localLiveSeq = 3L)

        assertTrue(outcome is LiveMergeOutcome.Applied)
        val applied = outcome as LiveMergeOutcome.Applied
        assertNotNull(applied.conflictNotice)
        val mergedBlocks = loadNoteContent(applied.merged.contentJson)
        assertEquals("remote edit", (mergedBlocks[0] as NoteBlock.Text).text)
    }

    @Test
    fun threeWayMerge_cleanlyMergesOfflineAndOnlineDifferentBlocksAndNewBlocks() {
        val base = snapshot(
            blocks = listOf(
                NoteBlock.Text("b1", "Intro"),
                NoteBlock.Text("b2", "Details")
            ),
            version = 5L
        )
        val localOffline = snapshot(
            blocks = listOf(
                NoteBlock.Text("b1", "Intro"),
                NoteBlock.Text("b2", "Offline edited details"),
                NoteBlock.Checkbox("b3", checked = true, label = "Offline task")
            ),
            version = 5L
        )
        val remoteOnline = snapshot(
            blocks = listOf(
                NoteBlock.Text("b1", "Online edited intro"),
                NoteBlock.Text("b2", "Details"),
                NoteBlock.Text("b4", "Online added note")
            ),
            version = 7L
        )

        val result = LiveNoteConflictEngine.threeWayMerge(base, localOffline, remoteOnline)

        assertTrue(result is ThreeWayMergeResult.CleanMerge)
        val merged = (result as ThreeWayMergeResult.CleanMerge).merged
        assertEquals(7L, merged.version)
        val blocks = loadNoteContent(merged.contentJson).associateBy { it.id }
        assertEquals("Online edited intro", (blocks["b1"] as NoteBlock.Text).text)
        assertEquals("Offline edited details", (blocks["b2"] as NoteBlock.Text).text)
        assertEquals("Offline task", (blocks["b3"] as NoteBlock.Checkbox).label)
        assertEquals("Online added note", (blocks["b4"] as NoteBlock.Text).text)
    }

    @Test
    fun threeWayMerge_detectsConflictWhenSameBlockEditedDifferently() {
        val base = snapshot(blocks = listOf(NoteBlock.Text("b1", "Base")), version = 5L)
        val local = snapshot(blocks = listOf(NoteBlock.Text("b1", "Offline rewrite")), version = 5L)
        val remote = snapshot(blocks = listOf(NoteBlock.Text("b1", "Online rewrite")), version = 6L)

        val result = LiveNoteConflictEngine.threeWayMerge(base, local, remote)

        assertTrue(result is ThreeWayMergeResult.Conflict)
        val conflict = result as ThreeWayMergeResult.Conflict
        assertTrue("block:b1" in conflict.conflictingFields)
    }
}
