package com.example.personal_management_app.data.crdt

import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteHeading
import com.example.personal_management_app.ui.components.note.NoteInlineStyle
import com.example.personal_management_app.ui.components.note.NotePanelType
import com.example.personal_management_app.ui.components.note.newNoteBlockId
import org.automerge.AmValue
import org.automerge.ChangeHash
import org.automerge.Cursor
import org.automerge.Document
import org.automerge.ExpandMark
import org.automerge.ObjectId
import org.automerge.ObjectType
import org.automerge.Read
import org.automerge.SyncState
import org.automerge.Transaction
import kotlin.math.max
import kotlin.math.min

data class TextDiff(
    val start: Int,
    val deleteCount: Int,
    val inserted: String
)

data class CrdtCursorAnchor(
    val cursor: Cursor?,
    val afterAnchoredChar: Boolean,
    val fallbackIndex: Int
)

data class CrdtSelectionSnapshot(
    val start: CrdtCursorAnchor,
    val end: CrdtCursorAnchor
)

fun computeTextDiff(oldText: String, newText: String): TextDiff? {
    if (oldText == newText) return null
    val shared = min(oldText.length, newText.length)
    var prefix = 0
    while (prefix < shared && oldText[prefix] == newText[prefix]) {
        prefix++
    }
    var suffix = 0
    while (
        suffix < shared - prefix &&
        oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
    ) {
        suffix++
    }
    val deleteCount = oldText.length - prefix - suffix
    val inserted = newText.substring(prefix, newText.length - suffix)
    if (deleteCount == 0 && inserted.isEmpty()) return null
    return TextDiff(
        start = prefix,
        deleteCount = deleteCount,
        inserted = inserted
    )
}

class NoteCrdtDocument private constructor(
    private val doc: Document
) : AutoCloseable {

    private data class BlockLocation(
        val listObj: ObjectId,
        val index: Long,
        val blockObj: ObjectId
    )

    fun project(): NoteCrdtProjection = NoteCrdtProjector.project(doc)

    fun save(): ByteArray = doc.save()

    fun getHeads(): Array<ChangeHash> = doc.getHeads()

    fun encodeChangesSince(heads: Array<ChangeHash>): ByteArray = doc.encodeChangesSince(heads)

    fun fork(actorId: ByteArray? = null): NoteCrdtDocument {
        val forked = if (actorId != null) doc.fork(actorId) else doc.fork()
        return NoteCrdtDocument(forked)
    }

    fun applyTitleDiff(oldTitle: String, newTitle: String): ByteArray? {
        if (oldTitle == newTitle) return null
        return mutate { tx ->
            val titleObj = ensureTextObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE)
            val currentText = tx.text(titleObj).orElse("")
            val diff = computeTextDiff(currentText, newTitle) ?: return@mutate false
            tx.spliceText(titleObj, diff.start.toLong(), diff.deleteCount.toLong(), diff.inserted)
            true
        }
    }

    fun applyTitleInlineMark(
        start: Int,
        end: Int,
        style: NoteInlineStyle,
        enabled: Boolean
    ): ByteArray? {
        return mutate { tx ->
            val titleObj = ensureTextObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE)
            applyMarkOnTextObj(tx, titleObj, start, end, style, enabled)
        }
    }

    fun clearTitleInlineMarks(start: Int, end: Int): ByteArray? {
        return mutate { tx ->
            val titleObj = ensureTextObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE)
            clearAllMarksOnTextObj(tx, titleObj, start, end)
        }
    }

    fun clearAllTitleInlineMarks(): ByteArray? {
        return mutate { tx ->
            val titleObj = ensureTextObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE)
            val len = tx.length(titleObj).toInt()
            clearAllMarksOnTextObj(tx, titleObj, 0, len)
        }
    }

    fun applyTextDiff(blockId: String, oldText: String, newText: String): ByteArray? {
        if (oldText == newText) return null
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val textObj = ensureTextObject(tx, location.blockObj, NoteCrdtSchema.KEY_TEXT)
            val currentText = tx.text(textObj).orElse("")
            val diff = computeTextDiff(currentText, newText) ?: return@mutate false
            tx.spliceText(textObj, diff.start.toLong(), diff.deleteCount.toLong(), diff.inserted)
            true
        }
    }

    fun applyInlineMark(
        blockId: String,
        start: Int,
        end: Int,
        style: NoteInlineStyle,
        enabled: Boolean
    ): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val textObj = ensureTextObject(tx, location.blockObj, NoteCrdtSchema.KEY_TEXT)
            applyMarkOnTextObj(tx, textObj, start, end, style, enabled)
        }
    }

    fun clearInlineMarks(blockId: String, start: Int, end: Int): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val textObj = ensureTextObject(tx, location.blockObj, NoteCrdtSchema.KEY_TEXT)
            clearAllMarksOnTextObj(tx, textObj, start, end)
        }
    }

    fun clearAllBlockInlineMarks(blockId: String): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val textObj = ensureTextObject(tx, location.blockObj, NoteCrdtSchema.KEY_TEXT)
            val len = tx.length(textObj).toInt()
            clearAllMarksOnTextObj(tx, textObj, 0, len)
        }
    }

    fun updatePanelType(blockId: String, panelType: NotePanelType): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val current = NoteCrdtProjector.readString(tx, location.blockObj, NoteCrdtSchema.KEY_PANEL_TYPE)
            if (current == panelType.name) return@mutate false
            tx.set(location.blockObj, NoteCrdtSchema.KEY_PANEL_TYPE, panelType.name)
            true
        }
    }

    fun updatePanelBackground(blockId: String, backgroundColor: String?): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val normalized = backgroundColor?.takeIf { it.isNotBlank() }
            if (normalized != null) {
                tx.set(location.blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR, normalized)
            } else {
                tx.setNull(location.blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR)
            }
            true
        }
    }

    fun togglePanelReaction(blockId: String, emoji: String): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val listObj = ensureListObject(tx, location.blockObj, NoteCrdtSchema.KEY_REACTIONS)
            val items = tx.listItems(listObj).orElse(null) ?: emptyArray()
            val existingIdx = items.indexOfFirst { (it as? AmValue.Str)?.value == emoji }
            if (existingIdx >= 0) {
                tx.delete(listObj, existingIdx.toLong())
            } else {
                tx.insert(listObj, items.size.toLong(), emoji)
            }
            true
        }
    }

    fun togglePanelPin(blockId: String): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val current = (tx.get(location.blockObj, NoteCrdtSchema.KEY_PINNED).orElse(null) as? AmValue.Bool)?.value ?: false
            tx.set(location.blockObj, NoteCrdtSchema.KEY_PINNED, !current)
            true
        }
    }

    fun togglePanelProgress(blockId: String): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val current = (tx.get(location.blockObj, NoteCrdtSchema.KEY_SHOW_PROGRESS).orElse(null) as? AmValue.Bool)?.value ?: false
            tx.set(location.blockObj, NoteCrdtSchema.KEY_SHOW_PROGRESS, !current)
            true
        }
    }

    fun updatePanelReminder(blockId: String, reminderJsonStr: String?): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            if (reminderJsonStr != null) {
                tx.set(location.blockObj, NoteCrdtSchema.KEY_REMINDER_JSON, reminderJsonStr)
            } else {
                tx.setNull(location.blockObj, NoteCrdtSchema.KEY_REMINDER_JSON)
            }
            true
        }
    }

    fun duplicatePanel(blockId: String): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val existing = NoteCrdtProjector.readBlock(tx, location.blockObj) as? NoteBlock.ModelBox
                ?: return@mutate false
            val cloned = cloneModelBoxWithNewIds(existing)
            val newMapObj = tx.insert(location.listObj, location.index + 1L, ObjectType.MAP)
            NoteCrdtProjector.writeBlock(tx, newMapObj, cloned)
            true
        }
    }

    fun movePanel(blockId: String, delta: Int): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val items = tx.listItems(location.listObj).orElse(null) ?: return@mutate false
            val currentBlocks = items.mapNotNull { item ->
                val mapVal = item as? AmValue.Map ?: return@mapNotNull null
                NoteCrdtProjector.readBlock(tx, mapVal.id)
            }
            val idx = currentBlocks.indexOfFirst { it.id == blockId }
            if (idx == -1) return@mutate false
            val targetIdx = (idx + delta).coerceIn(0, currentBlocks.lastIndex)
            if (idx == targetIdx) return@mutate false

            val reordered = currentBlocks.toMutableList().apply {
                val moved = removeAt(idx)
                add(targetIdx, moved)
            }
            for (i in items.size - 1 downTo 0) {
                tx.delete(location.listObj, i.toLong())
            }
            reordered.forEachIndexed { i, b ->
                val blockMapObj = tx.insert(location.listObj, i.toLong(), ObjectType.MAP)
                NoteCrdtProjector.writeBlock(tx, blockMapObj, b)
            }
            true
        }
    }

    private fun cloneModelBoxWithNewIds(box: NoteBlock.ModelBox): NoteBlock.ModelBox = box.copy(
        id = newNoteBlockId(),
        blocks = box.blocks.map { child ->
            when (child) {
                is NoteBlock.Text -> child.copy(id = newNoteBlockId())
                is NoteBlock.Checkbox -> child.copy(id = newNoteBlockId())
                is NoteBlock.Image -> child.copy(id = newNoteBlockId())
                is NoteBlock.Audio -> child.copy(id = newNoteBlockId())
                is NoteBlock.ModelBox -> cloneModelBoxWithNewIds(child)
            }
        }
    )

    fun replaceAllBlocks(blocks: List<NoteBlock>): ByteArray? {
        return mutate { tx ->
            val listObj = ensureListObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_BLOCKS)
            val currentLen = tx.length(listObj).toInt()
            for (i in currentLen - 1 downTo 0) {
                tx.delete(listObj, i.toLong())
            }
            blocks.forEachIndexed { idx, block ->
                val blockMapObj = tx.insert(listObj, idx.toLong(), ObjectType.MAP)
                NoteCrdtProjector.writeBlock(tx, blockMapObj, block)
            }
            true
        }
    }

    fun updateBlockHeading(blockId: String, heading: NoteHeading): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val current = NoteCrdtProjector.readString(tx, location.blockObj, NoteCrdtSchema.KEY_HEADING)
            if (current == heading.name) return@mutate false
            tx.set(location.blockObj, NoteCrdtSchema.KEY_HEADING, heading.name)
            true
        }
    }

    fun updateCheckboxChecked(blockId: String, checked: Boolean): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            val current = (tx.get(location.blockObj, NoteCrdtSchema.KEY_CHECKED).orElse(null) as? AmValue.Bool)?.value
            if (current == checked) return@mutate false
            tx.set(location.blockObj, NoteCrdtSchema.KEY_CHECKED, checked)
            true
        }
    }

    fun updateBackgroundColor(backgroundColor: String): ByteArray? {
        return mutate { tx ->
            val current = NoteCrdtProjector.readString(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_BACKGROUND_COLOR)
            if (current == backgroundColor) return@mutate false
            tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_BACKGROUND_COLOR, backgroundColor)
            true
        }
    }

    fun updateTitleStyle(style: NoteTextStyle): ByteArray? {
        return mutate { tx ->
            val styleObj = ensureMapObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE_STYLE)
            NoteCrdtProjector.writeTextStyle(tx, styleObj, style)
            true
        }
    }

    fun updateContentStyle(style: NoteTextStyle): ByteArray? {
        return mutate { tx ->
            val styleObj = ensureMapObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_CONTENT_STYLE)
            NoteCrdtProjector.writeTextStyle(tx, styleObj, style)
            true
        }
    }

    fun upsertBlock(
        block: NoteBlock,
        index: Int? = null,
        parentModelBoxId: String? = null
    ): ByteArray? {
        return mutate { tx ->
            val existing = findBlockLocation(tx, block.id)
            if (existing != null) {
                updateExistingBlock(tx, existing.blockObj, block)
                return@mutate true
            }

            val targetListObj = resolveBlocksList(tx, parentModelBoxId) ?: return@mutate false
            val listLength = tx.length(targetListObj).toInt()
            val insertIdx = (index ?: listLength).coerceIn(0, listLength).toLong()
            val blockMapObj = tx.insert(targetListObj, insertIdx, ObjectType.MAP)
            NoteCrdtProjector.writeBlock(tx, blockMapObj, block)
            true
        }
    }

    fun deleteBlock(blockId: String): ByteArray? {
        return mutate { tx ->
            val location = findBlockLocation(tx, blockId) ?: return@mutate false
            tx.delete(location.listObj, location.index)
            true
        }
    }

    fun reorderBlocks(
        orderedBlockIds: List<String>,
        parentModelBoxId: String? = null
    ): ByteArray? {
        return mutate { tx ->
            val listObj = resolveBlocksList(tx, parentModelBoxId) ?: return@mutate false
            val items = tx.listItems(listObj).orElse(null) ?: return@mutate false
            if (items.isEmpty()) return@mutate false

            val currentBlocks = items.mapNotNull { item ->
                val mapVal = item as? AmValue.Map ?: return@mapNotNull null
                NoteCrdtProjector.readBlock(tx, mapVal.id)
            }
            val currentIds = currentBlocks.map { it.id }
            val byId = currentBlocks.associateBy { it.id }

            val reordered = mutableListOf<NoteBlock>()
            val seen = HashSet<String>(currentBlocks.size)
            for (id in orderedBlockIds) {
                val b = byId[id] ?: continue
                if (seen.add(id)) {
                    reordered.add(b)
                }
            }
            for (b in currentBlocks) {
                if (seen.add(b.id)) {
                    reordered.add(b)
                }
            }

            if (reordered.map { it.id } == currentIds) return@mutate false

            for (i in items.size - 1 downTo 0) {
                tx.delete(listObj, i.toLong())
            }
            reordered.forEachIndexed { idx, block ->
                val blockMapObj = tx.insert(listObj, idx.toLong(), ObjectType.MAP)
                NoteCrdtProjector.writeBlock(tx, blockMapObj, block)
            }
            true
        }
    }

    fun makeTitleCursor(index: Int): Cursor? {
        val titleVal = doc.get(ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE).orElse(null) as? AmValue.Text
            ?: return null
        val len = doc.length(titleVal.id).toInt()
        if (len == 0) return null
        return doc.makeCursor(titleVal.id, index.coerceIn(0, len - 1).toLong())
    }

    fun lookupTitleCursorIndex(cursor: Cursor): Int? {
        val titleVal = doc.get(ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE).orElse(null) as? AmValue.Text
            ?: return null
        return doc.lookupCursorIndex(titleVal.id, cursor).toInt()
    }

    fun makeBlockTextCursor(blockId: String, index: Int): Cursor? {
        val location = findBlockLocation(doc, blockId) ?: return null
        val textVal = doc.get(location.blockObj, NoteCrdtSchema.KEY_TEXT).orElse(null) as? AmValue.Text
            ?: return null
        val len = doc.length(textVal.id).toInt()
        if (len == 0) return null
        return doc.makeCursor(textVal.id, index.coerceIn(0, len - 1).toLong())
    }

    fun lookupBlockTextCursorIndex(blockId: String, cursor: Cursor): Int? {
        val location = findBlockLocation(doc, blockId) ?: return null
        val textVal = doc.get(location.blockObj, NoteCrdtSchema.KEY_TEXT).orElse(null) as? AmValue.Text
            ?: return null
        return doc.lookupCursorIndex(textVal.id, cursor).toInt()
    }

    fun captureTitleSelection(start: Int, end: Int): CrdtSelectionSnapshot? {
        val titleVal = doc.get(ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE).orElse(null) as? AmValue.Text
            ?: return null
        return captureSelectionOnTextObj(titleVal.id, start, end)
    }

    fun resolveTitleSelection(snapshot: CrdtSelectionSnapshot): Pair<Int, Int>? {
        val titleVal = doc.get(ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE).orElse(null) as? AmValue.Text
            ?: return null
        return resolveSelectionOnTextObj(titleVal.id, snapshot)
    }

    fun captureBlockSelection(blockId: String, start: Int, end: Int): CrdtSelectionSnapshot? {
        val location = findBlockLocation(doc, blockId) ?: return null
        val textVal = doc.get(location.blockObj, NoteCrdtSchema.KEY_TEXT).orElse(null) as? AmValue.Text
            ?: return null
        return captureSelectionOnTextObj(textVal.id, start, end)
    }

    fun resolveBlockSelection(blockId: String, snapshot: CrdtSelectionSnapshot): Pair<Int, Int>? {
        val location = findBlockLocation(doc, blockId) ?: return null
        val textVal = doc.get(location.blockObj, NoteCrdtSchema.KEY_TEXT).orElse(null) as? AmValue.Text
            ?: return null
        return resolveSelectionOnTextObj(textVal.id, snapshot)
    }

    fun applyRemoteDelta(delta: ByteArray): NoteCrdtProjection {
        if (delta.isNotEmpty()) {
            doc.applyEncodedChanges(delta)
        }
        return project()
    }

    fun merge(other: NoteCrdtDocument): NoteCrdtProjection {
        doc.merge(other.doc)
        return project()
    }

    fun generateSyncMessage(syncState: SyncState): ByteArray? =
        doc.generateSyncMessage(syncState).orElse(null)

    fun receiveSyncMessage(syncState: SyncState, message: ByteArray): NoteCrdtProjection {
        doc.receiveSyncMessage(syncState, message)
        return project()
    }

    override fun close() {
        doc.free()
    }

    private inline fun mutate(block: (Transaction) -> Boolean): ByteArray? {
        val prevHeads = doc.getHeads()
        var committed = false
        doc.startTransaction().use { tx ->
            if (block(tx)) {
                tx.commit()
                committed = true
            } else {
                tx.rollback()
            }
        }
        if (!committed) return null
        val delta = doc.encodeChangesSince(prevHeads)
        return if (delta.isEmpty()) null else delta
    }

    private fun applyMarkOnTextObj(
        tx: Transaction,
        textObj: ObjectId,
        start: Int,
        end: Int,
        style: NoteInlineStyle,
        enabled: Boolean
    ): Boolean {
        val textLen = tx.length(textObj).toInt()
        val from = min(start, end).coerceIn(0, textLen).toLong()
        val to = max(start, end).coerceIn(0, textLen).toLong()
        if (from >= to) return false
        val markName = NoteCrdtSchema.markNameFor(style)
        if (enabled) {
            tx.mark(textObj, from, to, markName, true, ExpandMark.AFTER)
        } else {
            tx.unmark(textObj, markName, from, to, ExpandMark.AFTER)
        }
        return true
    }

    private fun clearAllMarksOnTextObj(
        tx: Transaction,
        textObj: ObjectId,
        start: Int,
        end: Int
    ): Boolean {
        val textLen = tx.length(textObj).toInt()
        val from = min(start, end).coerceIn(0, textLen).toLong()
        val to = max(start, end).coerceIn(0, textLen).toLong()
        if (from >= to) return false
        for (style in NoteInlineStyle.entries) {
            val markName = NoteCrdtSchema.markNameFor(style)
            tx.unmark(textObj, markName, from, to, ExpandMark.AFTER)
        }
        return true
    }

    private fun captureSelectionOnTextObj(
        textObj: ObjectId,
        start: Int,
        end: Int
    ): CrdtSelectionSnapshot {
        val len = doc.length(textObj).toInt()
        return CrdtSelectionSnapshot(
            start = makeAnchor(textObj, len, start),
            end = makeAnchor(textObj, len, end)
        )
    }

    private fun makeAnchor(textObj: ObjectId, len: Int, index: Int): CrdtCursorAnchor {
        val clamped = index.coerceIn(0, len)
        if (len == 0) {
            return CrdtCursorAnchor(cursor = null, afterAnchoredChar = false, fallbackIndex = 0)
        }
        return if (clamped >= len) {
            CrdtCursorAnchor(
                cursor = doc.makeCursor(textObj, (len - 1).toLong()),
                afterAnchoredChar = true,
                fallbackIndex = len
            )
        } else {
            CrdtCursorAnchor(
                cursor = doc.makeCursor(textObj, clamped.toLong()),
                afterAnchoredChar = false,
                fallbackIndex = clamped
            )
        }
    }

    private fun resolveSelectionOnTextObj(
        textObj: ObjectId,
        snapshot: CrdtSelectionSnapshot
    ): Pair<Int, Int> {
        val len = doc.length(textObj).toInt()
        val resolvedStart = resolveAnchor(textObj, len, snapshot.start)
        val resolvedEnd = resolveAnchor(textObj, len, snapshot.end)
        return resolvedStart to resolvedEnd
    }

    private fun resolveAnchor(textObj: ObjectId, len: Int, anchor: CrdtCursorAnchor): Int {
        if (len == 0) return 0
        val cursor = anchor.cursor ?: return anchor.fallbackIndex.coerceIn(0, len)
        val base = runCatching { doc.lookupCursorIndex(textObj, cursor).toInt() }
            .getOrElse { anchor.fallbackIndex }
        val adjusted = if (anchor.afterAnchoredChar) base + 1 else base
        return adjusted.coerceIn(0, len)
    }

    private fun updateExistingBlock(tx: Transaction, blockObj: ObjectId, block: NoteBlock) {
        val currentType = NoteCrdtProjector.readString(tx, blockObj, NoteCrdtSchema.KEY_TYPE)
        val targetType = when (block) {
            is NoteBlock.Text -> NoteCrdtSchema.TYPE_TEXT
            is NoteBlock.Checkbox -> NoteCrdtSchema.TYPE_CHECKBOX
            is NoteBlock.Image -> NoteCrdtSchema.TYPE_IMAGE
            is NoteBlock.Audio -> NoteCrdtSchema.TYPE_AUDIO
            is NoteBlock.ModelBox -> NoteCrdtSchema.TYPE_MODEL_BOX
        }
        if (currentType != targetType) {
            NoteCrdtProjector.writeBlock(tx, blockObj, block)
            return
        }

        when (block) {
            is NoteBlock.Text -> {
                val textObj = ensureTextObject(tx, blockObj, NoteCrdtSchema.KEY_TEXT)
                val currentText = tx.text(textObj).orElse("")
                computeTextDiff(currentText, block.text)?.let { diff ->
                    tx.spliceText(textObj, diff.start.toLong(), diff.deleteCount.toLong(), diff.inserted)
                }
                tx.set(blockObj, NoteCrdtSchema.KEY_HEADING, block.heading.name)
            }

            is NoteBlock.Checkbox -> {
                val textObj = ensureTextObject(tx, blockObj, NoteCrdtSchema.KEY_TEXT)
                val currentText = tx.text(textObj).orElse("")
                computeTextDiff(currentText, block.label)?.let { diff ->
                    tx.spliceText(textObj, diff.start.toLong(), diff.deleteCount.toLong(), diff.inserted)
                }
                tx.set(blockObj, NoteCrdtSchema.KEY_HEADING, block.heading.name)
                tx.set(blockObj, NoteCrdtSchema.KEY_CHECKED, block.checked)
            }

            is NoteBlock.Image -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_URI, block.uri)
            }

            is NoteBlock.Audio -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_URI, block.uri)
                tx.set(blockObj, NoteCrdtSchema.KEY_DURATION_MS, block.durationMs.toDouble())
                tx.set(blockObj, NoteCrdtSchema.KEY_TITLE, block.title)
            }

            is NoteBlock.ModelBox -> {
                val textObj = ensureTextObject(tx, blockObj, NoteCrdtSchema.KEY_TEXT)
                val currentText = tx.text(textObj).orElse("")
                computeTextDiff(currentText, block.title)?.let { diff ->
                    tx.spliceText(textObj, diff.start.toLong(), diff.deleteCount.toLong(), diff.inserted)
                }
                tx.set(blockObj, NoteCrdtSchema.KEY_HEADING, block.titleHeading.name)
                tx.set(blockObj, NoteCrdtSchema.KEY_PANEL_TYPE, block.type.name)
                if (block.backgroundColor != null) {
                    tx.set(blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR, block.backgroundColor)
                } else {
                    tx.setNull(blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR)
                }
                tx.set(blockObj, NoteCrdtSchema.KEY_PINNED, block.pinned)
                tx.set(blockObj, NoteCrdtSchema.KEY_SHOW_PROGRESS, block.showProgress)
            }
        }
    }

    private fun resolveBlocksList(tx: Transaction, parentModelBoxId: String?): ObjectId? {
        if (parentModelBoxId == null) {
            return ensureListObject(tx, ObjectId.ROOT, NoteCrdtSchema.KEY_BLOCKS)
        }
        val parent = findBlockLocation(tx, parentModelBoxId) ?: return null
        return ensureListObject(tx, parent.blockObj, NoteCrdtSchema.KEY_BLOCKS)
    }

    private fun ensureTextObject(tx: Transaction, parentObj: ObjectId, key: String): ObjectId {
        val existing = tx.get(parentObj, key).orElse(null)
        if (existing is AmValue.Text) return existing.id
        val created = tx.set(parentObj, key, ObjectType.TEXT)
        if (existing is AmValue.Str && existing.value.isNotEmpty()) {
            tx.spliceText(created, 0L, 0L, existing.value)
        }
        return created
    }

    private fun ensureMapObject(tx: Transaction, parentObj: ObjectId, key: String): ObjectId {
        val existing = tx.get(parentObj, key).orElse(null)
        if (existing is AmValue.Map) return existing.id
        return tx.set(parentObj, key, ObjectType.MAP)
    }

    private fun ensureListObject(tx: Transaction, parentObj: ObjectId, key: String): ObjectId {
        val existing = tx.get(parentObj, key).orElse(null)
        if (existing is AmValue.List) return existing.id
        return tx.set(parentObj, key, ObjectType.LIST)
    }

    private fun findBlockLocation(read: Read, blockId: String): BlockLocation? {
        val rootList = read.get(ObjectId.ROOT, NoteCrdtSchema.KEY_BLOCKS).orElse(null) as? AmValue.List
            ?: return null
        return findBlockInList(read, rootList.id, blockId)
    }

    private fun findBlockInList(read: Read, listObj: ObjectId, blockId: String): BlockLocation? {
        val items = read.listItems(listObj).orElse(null) ?: return null
        items.forEachIndexed { idx, item ->
            val mapVal = item as? AmValue.Map ?: return@forEachIndexed
            val id = NoteCrdtProjector.readString(read, mapVal.id, NoteCrdtSchema.KEY_ID)
            if (id == blockId) {
                return BlockLocation(listObj = listObj, index = idx.toLong(), blockObj = mapVal.id)
            }
            val nestedList = read.get(mapVal.id, NoteCrdtSchema.KEY_BLOCKS).orElse(null) as? AmValue.List
            if (nestedList != null) {
                val found = findBlockInList(read, nestedList.id, blockId)
                if (found != null) return found
            }
        }
        return null
    }

    companion object {
        fun empty(actorId: ByteArray? = null): NoteCrdtDocument =
            fromProjection(NoteCrdtProjection(), actorId)

        fun fromProjection(
            projection: NoteCrdtProjection,
            actorId: ByteArray? = null
        ): NoteCrdtDocument {
            val doc = if (actorId != null) Document(actorId) else Document()
            doc.startTransaction().use { tx ->
                NoteCrdtProjector.writeProjection(tx, projection)
                tx.commit()
            }
            return NoteCrdtDocument(doc)
        }

        fun fromContentDocument(
            title: String,
            contentDocument: NoteContentDocument,
            titleStyle: NoteTextStyle = NoteTextStyle(),
            contentStyle: NoteTextStyle = NoteTextStyle(),
            backgroundColor: String = NoteCrdtSchema.DEFAULT_BACKGROUND_COLOR,
            actorId: ByteArray? = null
        ): NoteCrdtDocument = fromProjection(
            projection = NoteCrdtProjection(
                title = title,
                titleSpans = contentDocument.titleSpans,
                titleStyle = titleStyle,
                contentStyle = contentStyle,
                backgroundColor = backgroundColor,
                blocks = contentDocument.blocks
            ),
            actorId = actorId
        )

        fun load(bytes: ByteArray): NoteCrdtDocument = NoteCrdtDocument(Document.load(bytes))
    }
}