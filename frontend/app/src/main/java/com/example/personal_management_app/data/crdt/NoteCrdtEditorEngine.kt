package com.example.personal_management_app.data.crdt

import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteCaret
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteHeading
import com.example.personal_management_app.ui.components.note.NoteInlineStyle
import com.example.personal_management_app.ui.components.note.NotePanelType
import com.example.personal_management_app.ui.components.note.NoteStyleTarget
import org.automerge.ChangeHash
import java.io.Closeable
import java.util.Base64

/**
 * Instructs a [com.example.personal_management_app.ui.components.note.NoteStyledField] to restore
 * a CRDT-resolved caret/selection range after a remote delta is applied.
 */
data class NoteCaretOverride(
    val target: NoteStyleTarget,
    val blockId: String,
    val start: Int,
    val end: Int,
    val revision: Long
)

/**
 * Output of applying one or more remote CRDT deltas, containing the updated UI projection
 * and an optional relative-cursor caret override for the currently focused field.
 */
data class CrdtRemoteApplyResult(
    val projection: NoteCrdtProjection,
    val caretOverride: NoteCaretOverride?
)

/**
 * Output of applying a local editor mutation against the Automerge document.
 */
data class CrdtLocalMutationResult(
    val delta: ByteArray?,
    val projection: NoteCrdtProjection
)

/**
 * Stateful CRDT editor controller used by [com.example.personal_management_app.viewmodel.NoteEditViewModel].
 *
 * Responsibilities:
 * - Owns the active [NoteCrdtDocument] replica.
 * - Buffers incoming remote deltas while the Android IME has an active composition
 *   (protecting Vietnamese Telex/VNI diacritics from being overwritten mid-word).
 * - Captures Automerge relative [org.automerge.Cursor] anchors before applying remote deltas
 *   and resolves the shifted caret/selection range afterward so the user's cursor never jumps.
 */
class NoteCrdtEditorEngine(
    private var doc: NoteCrdtDocument
) : Closeable {

    private val pendingRemoteDeltas = ArrayDeque<ByteArray>()
    private var isComposing: Boolean = false
    private var caretOverrideRevision: Long = 0L

    val hasPendingRemoteDeltas: Boolean
        get() = pendingRemoteDeltas.isNotEmpty()

    val composing: Boolean
        get() = isComposing

    fun project(): NoteCrdtProjection = doc.project()

    fun save(): ByteArray = doc.save()

    fun getHeads(): Array<ChangeHash> = doc.getHeads()

    fun getHeadsBase64(): List<String> =
        doc.getHeads().map { Base64.getEncoder().encodeToString(it.bytes) }

    fun encodeChangesSince(heads: Array<ChangeHash>): ByteArray =
        doc.encodeChangesSince(heads)

    /**
     * Computes the binary changes a peer with [peerHeadsBase64] is missing from this replica.
     * Returns `null` when both replicas already share identical heads.
     */
    fun encodeDeltaForPeerHeads(peerHeadsBase64: List<String>): ByteArray? {
        val localHeads = doc.getHeads()
        val localHeadsB64 = localHeads.map { Base64.getEncoder().encodeToString(it.bytes) }
        if (localHeadsB64.toSet() == peerHeadsBase64.toSet()) {
            return null
        }
        if (peerHeadsBase64.isNotEmpty()) {
            val minimal = runCatching {
                val decoded = peerHeadsBase64.map {
                    DecodedChangeHash(Base64.getDecoder().decode(it))
                }.toTypedArray<ChangeHash>()
                doc.encodeChangesSince(decoded)
            }.getOrNull()
            if (minimal != null && minimal.isNotEmpty()) {
                return minimal
            }
        }
        val snapshot = doc.save()
        return if (snapshot.isNotEmpty()) snapshot else null
    }

    private class DecodedChangeHash(bytes: ByteArray) : ChangeHash(bytes)

    /**
     * Replaces the underlying CRDT document (e.g., when Room emits a refreshed server state
     * while the editor has no local dirty edits).
     */
    fun resetDocument(nextDoc: NoteCrdtDocument) {
        val old = doc
        doc = nextDoc
        pendingRemoteDeltas.clear()
        old.close()
    }

    /**
     * Updates IME composition state. When composition transitions from `true` to `false`
     * (e.g., Vietnamese Telex word committed or field unfocused), any buffered remote deltas
     * are flushed immediately while preserving the caret via Automerge relative cursors.
     */
    fun setComposing(
        composing: Boolean,
        currentCaret: NoteCaret
    ): CrdtRemoteApplyResult? {
        val wasComposing = isComposing
        isComposing = composing
        if (wasComposing && !composing && pendingRemoteDeltas.isNotEmpty()) {
            return flushPendingRemoteDeltas(currentCaret)
        }
        return null
    }

    /**
     * Receives a remote CRDT binary delta.
     * - If the focused field currently has an active IME composition, the delta is buffered
     *   and `null` is returned so Compose does not clobber the composing text.
     * - Otherwise, the delta is applied immediately with relative cursor preservation.
     */
    fun receiveRemoteDelta(
        delta: ByteArray,
        currentCaret: NoteCaret
    ): CrdtRemoteApplyResult? {
        if (delta.isEmpty()) return null
        if (isComposing) {
            pendingRemoteDeltas.addLast(delta)
            return null
        }
        return applyDeltasWithCaretPreservation(listOf(delta), currentCaret)
    }

    /**
     * Explicitly flushes all buffered remote deltas (e.g., on idle boundary or save).
     */
    fun flushPendingRemoteDeltas(currentCaret: NoteCaret): CrdtRemoteApplyResult? {
        if (pendingRemoteDeltas.isEmpty()) return null
        val batch = ArrayList<ByteArray>(pendingRemoteDeltas.size)
        while (pendingRemoteDeltas.isNotEmpty()) {
            batch.add(pendingRemoteDeltas.removeFirst())
        }
        return applyDeltasWithCaretPreservation(batch, currentCaret)
    }

    fun applyTitleDiff(oldTitle: String, newTitle: String): CrdtLocalMutationResult {
        val delta = doc.applyTitleDiff(oldTitle, newTitle)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun applyTextDiff(blockId: String, oldText: String, newText: String): CrdtLocalMutationResult {
        val delta = doc.applyTextDiff(blockId, oldText, newText)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun applyTitleInlineMark(
        start: Int,
        end: Int,
        style: NoteInlineStyle,
        enabled: Boolean
    ): CrdtLocalMutationResult {
        val delta = doc.applyTitleInlineMark(start, end, style, enabled)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun applyInlineMark(
        blockId: String,
        start: Int,
        end: Int,
        style: NoteInlineStyle,
        enabled: Boolean
    ): CrdtLocalMutationResult {
        val delta = doc.applyInlineMark(blockId, start, end, style, enabled)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun clearTitleInlineMarks(start: Int, end: Int): CrdtLocalMutationResult {
        val delta = doc.clearTitleInlineMarks(start, end)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun clearAllTitleInlineMarks(): CrdtLocalMutationResult {
        val delta = doc.clearAllTitleInlineMarks()
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun clearInlineMarks(blockId: String, start: Int, end: Int): CrdtLocalMutationResult {
        val delta = doc.clearInlineMarks(blockId, start, end)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun clearAllBlockInlineMarks(blockId: String): CrdtLocalMutationResult {
        val delta = doc.clearAllBlockInlineMarks(blockId)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updateTitleStyle(style: NoteTextStyle): CrdtLocalMutationResult {
        val delta = doc.updateTitleStyle(style)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updateContentStyle(style: NoteTextStyle): CrdtLocalMutationResult {
        val delta = doc.updateContentStyle(style)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updateBlockHeading(blockId: String, heading: NoteHeading): CrdtLocalMutationResult {
        val delta = doc.updateBlockHeading(blockId, heading)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updateCheckboxChecked(blockId: String, checked: Boolean): CrdtLocalMutationResult {
        val delta = doc.updateCheckboxChecked(blockId, checked)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updateBackgroundColor(backgroundColor: String): CrdtLocalMutationResult {
        val delta = doc.updateBackgroundColor(backgroundColor)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updatePanelType(blockId: String, panelType: NotePanelType): CrdtLocalMutationResult {
        val delta = doc.updatePanelType(blockId, panelType)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updatePanelBackground(blockId: String, backgroundColor: String?): CrdtLocalMutationResult {
        val delta = doc.updatePanelBackground(blockId, backgroundColor)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updatePanelName(blockId: String, name: String): CrdtLocalMutationResult {
        val delta = doc.updatePanelName(blockId, name)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updatePanelPinned(blockId: String, pinned: Boolean): CrdtLocalMutationResult {
        val delta = doc.updatePanelPinned(blockId, pinned)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updatePanelShowBorder(blockId: String, showBorder: Boolean): CrdtLocalMutationResult {
        val delta = doc.updatePanelShowBorder(blockId, showBorder)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun updatePanelShowProgress(blockId: String, showProgress: Boolean): CrdtLocalMutationResult {
        val delta = doc.updatePanelShowProgress(blockId, showProgress)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun upsertBlock(
        block: NoteBlock,
        index: Int? = null,
        parentModelBoxId: String? = null
    ): CrdtLocalMutationResult {
        val delta = doc.upsertBlock(block, index, parentModelBoxId)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun deleteBlock(blockId: String): CrdtLocalMutationResult {
        val delta = doc.deleteBlock(blockId)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    fun replaceAllBlocks(blocks: List<NoteBlock>): CrdtLocalMutationResult {
        val delta = doc.replaceAllBlocks(blocks)
        return CrdtLocalMutationResult(delta, doc.project())
    }

    override fun close() {
        pendingRemoteDeltas.clear()
        doc.close()
    }

    private fun applyDeltasWithCaretPreservation(
        deltas: List<ByteArray>,
        currentCaret: NoteCaret
    ): CrdtRemoteApplyResult {
        val snapshot = captureCaretSnapshot(currentCaret)

        var projection = doc.project()
        for (delta in deltas) {
            if (delta.isNotEmpty()) {
                projection = doc.applyRemoteDelta(delta)
            }
        }

        val resolved = snapshot?.let { resolveCaretSnapshot(currentCaret, it) }
        val override = resolved?.let { (newStart, newEnd) ->
            caretOverrideRevision += 1L
            NoteCaretOverride(
                target = currentCaret.target,
                blockId = currentCaret.blockId,
                start = newStart,
                end = newEnd,
                revision = caretOverrideRevision
            )
        }
        return CrdtRemoteApplyResult(
            projection = projection,
            caretOverride = override
        )
    }

    private fun captureCaretSnapshot(caret: NoteCaret): CrdtSelectionSnapshot? {
        return when (caret.target) {
            NoteStyleTarget.Title -> doc.captureTitleSelection(caret.start, caret.end)
            NoteStyleTarget.Text,
            NoteStyleTarget.Checkbox,
            NoteStyleTarget.PanelTitle -> {
                if (caret.blockId.isBlank()) null
                else doc.captureBlockSelection(caret.blockId, caret.start, caret.end)
            }
            NoteStyleTarget.None -> null
        }
    }

    private fun resolveCaretSnapshot(
        caret: NoteCaret,
        snapshot: CrdtSelectionSnapshot
    ): Pair<Int, Int>? {
        return when (caret.target) {
            NoteStyleTarget.Title -> doc.resolveTitleSelection(snapshot)
            NoteStyleTarget.Text,
            NoteStyleTarget.Checkbox,
            NoteStyleTarget.PanelTitle -> {
                if (caret.blockId.isBlank()) null
                else doc.resolveBlockSelection(caret.blockId, snapshot)
            }
            NoteStyleTarget.None -> null
        }
    }

    companion object {
        fun fromStateOrContent(
            crdtState: ByteArray?,
            title: String,
            contentDocument: NoteContentDocument,
            titleStyle: NoteTextStyle,
            contentStyle: NoteTextStyle,
            backgroundColor: String,
            actorId: ByteArray? = null
        ): NoteCrdtEditorEngine {
            val loaded = if (crdtState != null && crdtState.isNotEmpty()) {
                runCatching { NoteCrdtDocument.load(crdtState) }.getOrNull()
            } else {
                null
            }
            val doc = loaded ?: NoteCrdtDocument.fromContentDocument(
                title = title,
                contentDocument = contentDocument,
                titleStyle = titleStyle,
                contentStyle = contentStyle,
                backgroundColor = backgroundColor,
                actorId = actorId
            )
            return NoteCrdtEditorEngine(doc)
        }
    }
}
