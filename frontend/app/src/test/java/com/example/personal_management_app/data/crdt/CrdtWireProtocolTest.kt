package com.example.personal_management_app.data.crdt

import com.example.personal_management_app.data.realtime.CrdtCheckpointPayload
import com.example.personal_management_app.data.realtime.CrdtDeltaPayload
import com.example.personal_management_app.data.realtime.CrdtSyncReqPayload
import com.example.personal_management_app.data.realtime.CrdtSyncResPayload
import com.example.personal_management_app.data.realtime.MAX_ABLY_CRDT_DELTA_BASE64_CHARS
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteCaret
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteStyleTarget
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class CrdtWireProtocolTest {

    private val actorA = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
    private val actorB = byteArrayOf(16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun syncReqAndSyncResHandshakeDeliversOnlyMissingInFlightEdits() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Shared",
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
            NoteCrdtEditorEngine(docB).use { engineB ->
                // Initially both replicas have identical heads -> no sync_res needed
                val headsB = engineB.getHeadsBase64()
                assertNull(engineA.encodeDeltaForPeerHeads(headsB))

                // Peer A makes multiple un-checkpointed edits
                engineA.applyTextDiff("b1", "Hello", "Hello world")
                engineA.applyTextDiff("b1", "Hello world", "Hello world!")

                // Peer B joins/reconnects and sends crdt.sync_req with its heads
                val syncReq = CrdtSyncReqPayload(clientId = "user-b", headsBase64 = headsB)
                val deltaForB = engineA.encodeDeltaForPeerHeads(syncReq.headsBase64)
                assertNotNull(deltaForB)
                assertTrue(deltaForB!!.isNotEmpty())

                // Peer A replies with crdt.sync_res
                val syncRes = CrdtSyncResPayload(
                    clientId = "user-a",
                    targetClientId = syncReq.clientId,
                    deltaBase64 = Base64.getEncoder().encodeToString(deltaForB)
                )
                assertTrue(syncRes.deltaBase64.length <= MAX_ABLY_CRDT_DELTA_BASE64_CHARS)

                // Peer B applies sync_res and converges with Peer A
                val decoded = Base64.getDecoder().decode(syncRes.deltaBase64)
                val applied = engineB.receiveRemoteDelta(decoded, NoteCaret(NoteStyleTarget.Text, "b1", 5, 5))
                assertNotNull(applied)
                assertEquals("Hello world!", (applied!!.projection.blocks.single() as NoteBlock.Text).text)
                assertEquals(engineA.getHeadsBase64().toSet(), engineB.getHeadsBase64().toSet())
            }
        }
    }

    @Test
    fun coalescedBurstProducesSingleCompactDeltaUnderAblyLimit() {
        val base = NoteCrdtDocument.fromContentDocument(
            title = "Burst",
            contentDocument = NoteContentDocument(
                version = 2,
                blocks = listOf(NoteBlock.Text(id = "b1", text = ""))
            ),
            actorId = actorA
        )
        val docA = base.fork(actorA)
        val docB = base.fork(actorB)
        base.close()

        NoteCrdtEditorEngine(docA).use { engineA ->
            NoteCrdtEditorEngine(docB).use { engineB ->
                val lastPublishedHeads = engineA.getHeads()

                // Simulate typing a burst of characters within a 120ms debounce window
                var text = ""
                for (ch in "Co-editing fast!") {
                    val next = text + ch
                    engineA.applyTextDiff("b1", text, next)
                    text = next
                }

                val burstDelta = engineA.encodeChangesSince(lastPublishedHeads)
                val encoded = Base64.getEncoder().encodeToString(burstDelta)
                assertTrue(
                    "Expected 16-char burst Base64 delta < 4 KB, was ${encoded.length} chars",
                    encoded.length < 4096
                )
                assertTrue(encoded.length <= MAX_ABLY_CRDT_DELTA_BASE64_CHARS)

                val wire = json.encodeToString(CrdtDeltaPayload(clientId = "user-a", deltaBase64 = encoded))
                val parsed = json.decodeFromString<CrdtDeltaPayload>(wire)
                val res = engineB.receiveRemoteDelta(
                    Base64.getDecoder().decode(parsed.deltaBase64),
                    NoteCaret(NoteStyleTarget.None)
                )
                assertEquals("Co-editing fast!", (res!!.projection.blocks.single() as NoteBlock.Text).text)
            }
        }
    }

    @Test
    fun crdtCheckpointPayloadsDeserializeInlineAndUrlFallback() {
        val inlineJson = """
            {
              "noteId": "note-1",
              "version": 7,
              "updatedBy": "user-a",
              "updatedAt": "2026-12-13T14:00:00Z",
              "deltaBase64": "AQID"
            }
        """.trimIndent()
        val inline = json.decodeFromString<CrdtCheckpointPayload>(inlineJson)
        assertEquals("note-1", inline.noteId)
        assertEquals(7L, inline.version)
        assertEquals("AQID", inline.deltaBase64)
        assertNull(inline.checkpointUrl)

        val largeJson = """
            {
              "noteId": "note-1",
              "version": 8,
              "updatedBy": "user-a",
              "checkpointUrl": "/notes/note-1/crdt/state"
            }
        """.trimIndent()
        val large = json.decodeFromString<CrdtCheckpointPayload>(largeJson)
        assertEquals(8L, large.version)
        assertNull(large.deltaBase64)
        assertEquals("/notes/note-1/crdt/state", large.checkpointUrl)
    }
}
