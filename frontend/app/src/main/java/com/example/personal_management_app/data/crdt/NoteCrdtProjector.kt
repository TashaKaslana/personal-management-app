package com.example.personal_management_app.data.crdt

import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.dtos.NoteTextStyle
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteContentDocument
import com.example.personal_management_app.ui.components.note.NoteHeading
import com.example.personal_management_app.ui.components.note.NoteInlineStyle
import com.example.personal_management_app.ui.components.note.NotePanelType
import com.example.personal_management_app.ui.components.note.NoteTextSpan
import kotlinx.serialization.json.Json
import org.automerge.AmValue
import org.automerge.ExpandMark
import org.automerge.Mark
import org.automerge.ObjectId
import org.automerge.ObjectType
import org.automerge.Read
import org.automerge.Transaction

/**
 * Shared Automerge schema constants for Note CRDT documents.
 */
object NoteCrdtSchema {
    const val CURRENT_SCHEMA_VERSION = 1

    // Root map keys
    const val KEY_SCHEMA_VERSION = "schemaVersion"
    const val KEY_TITLE = "title"
    const val KEY_TITLE_STYLE = "titleStyle"
    const val KEY_CONTENT_STYLE = "contentStyle"
    const val KEY_BACKGROUND_COLOR = "backgroundColor"
    const val KEY_BLOCKS = "blocks"

    // NoteTextStyle map keys
    const val KEY_FONT_SIZE = "fontSize"
    const val KEY_BOLD = "bold"
    const val KEY_ITALIC = "italic"
    const val KEY_UNDERLINE = "underline"

    // Block map keys
    const val KEY_ID = "id"
    const val KEY_TYPE = "type"
    const val KEY_TEXT = "text"
    const val KEY_HEADING = "heading"
    const val KEY_CHECKED = "checked"
    const val KEY_URI = "uri"
    const val KEY_DURATION_MS = "durationMs"
    const val KEY_PANEL_TYPE = "panelType"
    const val KEY_REACTIONS = "reactions"
    const val KEY_PINNED = "pinned"
    const val KEY_SHOW_PROGRESS = "showProgress"
    const val KEY_REMINDER_JSON = "reminderJson"

    // Block type discriminators (match @SerialName on NoteBlock subclasses)
    const val TYPE_TEXT = "Text"
    const val TYPE_CHECKBOX = "Checkbox"
    const val TYPE_IMAGE = "Image"
    const val TYPE_AUDIO = "Audio"
    const val TYPE_MODEL_BOX = "ModelBox"

    // Peritext mark names
    const val MARK_BOLD = "bold"
    const val MARK_ITALIC = "italic"
    const val MARK_UNDERLINE = "underline"

    const val DEFAULT_BACKGROUND_COLOR = "white"

    fun markNameFor(style: NoteInlineStyle): String = when (style) {
        NoteInlineStyle.Bold -> MARK_BOLD
        NoteInlineStyle.Italic -> MARK_ITALIC
        NoteInlineStyle.Underline -> MARK_UNDERLINE
    }
}

/**
 * Immutable UI/persistence projection read out of an Automerge Note document.
 */
data class NoteCrdtProjection(
    val title: String = "",
    val titleSpans: List<NoteTextSpan> = emptyList(),
    val titleStyle: NoteTextStyle = NoteTextStyle(),
    val contentStyle: NoteTextStyle = NoteTextStyle(),
    val backgroundColor: String = NoteCrdtSchema.DEFAULT_BACKGROUND_COLOR,
    val blocks: List<NoteBlock> = emptyList()
) {
    fun toContentDocument(): NoteContentDocument = NoteContentDocument(
        version = 2,
        titleSpans = titleSpans,
        blocks = blocks
    )
}

/**
 * Bidirectional projector between [NoteCrdtProjection] / [NoteContentDocument] and
 * an Automerge [Read] / [Transaction].
 */
object NoteCrdtProjector {
    private val reminderJson = Json { ignoreUnknownKeys = true }

    fun writeProjection(tx: Transaction, projection: NoteCrdtProjection) {
        tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_SCHEMA_VERSION, NoteCrdtSchema.CURRENT_SCHEMA_VERSION)

        val titleObj = tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE, ObjectType.TEXT)
        writeTextAndSpans(tx, titleObj, projection.title, projection.titleSpans)

        val titleStyleObj = tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE_STYLE, ObjectType.MAP)
        writeTextStyle(tx, titleStyleObj, projection.titleStyle)

        val contentStyleObj = tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_CONTENT_STYLE, ObjectType.MAP)
        writeTextStyle(tx, contentStyleObj, projection.contentStyle)

        tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_BACKGROUND_COLOR, projection.backgroundColor)

        val blocksListObj = tx.set(ObjectId.ROOT, NoteCrdtSchema.KEY_BLOCKS, ObjectType.LIST)
        projection.blocks.forEachIndexed { index, block ->
            val blockMapObj = tx.insert(blocksListObj, index.toLong(), ObjectType.MAP)
            writeBlock(tx, blockMapObj, block)
        }
    }

    fun writeTextStyle(tx: Transaction, styleObj: ObjectId, style: NoteTextStyle) {
        tx.set(styleObj, NoteCrdtSchema.KEY_FONT_SIZE, style.fontSize.toDouble())
        tx.set(styleObj, NoteCrdtSchema.KEY_BOLD, style.bold)
        tx.set(styleObj, NoteCrdtSchema.KEY_ITALIC, style.italic)
        tx.set(styleObj, NoteCrdtSchema.KEY_UNDERLINE, style.underline)
    }

    fun writeBlock(tx: Transaction, blockObj: ObjectId, block: NoteBlock) {
        tx.set(blockObj, NoteCrdtSchema.KEY_ID, block.id)
        when (block) {
            is NoteBlock.Text -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_TYPE, NoteCrdtSchema.TYPE_TEXT)
                val textObj = tx.set(blockObj, NoteCrdtSchema.KEY_TEXT, ObjectType.TEXT)
                writeTextAndSpans(tx, textObj, block.text, block.spans)
                tx.set(blockObj, NoteCrdtSchema.KEY_HEADING, block.heading.name)
            }

            is NoteBlock.Checkbox -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_TYPE, NoteCrdtSchema.TYPE_CHECKBOX)
                val textObj = tx.set(blockObj, NoteCrdtSchema.KEY_TEXT, ObjectType.TEXT)
                writeTextAndSpans(tx, textObj, block.label, block.spans)
                tx.set(blockObj, NoteCrdtSchema.KEY_HEADING, block.heading.name)
                tx.set(blockObj, NoteCrdtSchema.KEY_CHECKED, block.checked)
            }

            is NoteBlock.Image -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_TYPE, NoteCrdtSchema.TYPE_IMAGE)
                tx.set(blockObj, NoteCrdtSchema.KEY_URI, block.uri)
            }

            is NoteBlock.Audio -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_TYPE, NoteCrdtSchema.TYPE_AUDIO)
                tx.set(blockObj, NoteCrdtSchema.KEY_URI, block.uri)
                tx.set(blockObj, NoteCrdtSchema.KEY_DURATION_MS, block.durationMs.toDouble())
                tx.set(blockObj, NoteCrdtSchema.KEY_TITLE, block.title)
            }

            is NoteBlock.ModelBox -> {
                tx.set(blockObj, NoteCrdtSchema.KEY_TYPE, NoteCrdtSchema.TYPE_MODEL_BOX)
                val textObj = tx.set(blockObj, NoteCrdtSchema.KEY_TEXT, ObjectType.TEXT)
                writeTextAndSpans(tx, textObj, block.title, block.titleSpans)
                tx.set(blockObj, NoteCrdtSchema.KEY_HEADING, block.titleHeading.name)
                tx.set(blockObj, NoteCrdtSchema.KEY_PANEL_TYPE, block.type.name)
                if (block.backgroundColor != null) {
                    tx.set(blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR, block.backgroundColor)
                } else {
                    tx.setNull(blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR)
                }
                tx.set(blockObj, NoteCrdtSchema.KEY_PINNED, block.pinned)
                tx.set(blockObj, NoteCrdtSchema.KEY_SHOW_PROGRESS, block.showProgress)
                if (block.reminder != null) {
                    tx.set(
                        blockObj,
                        NoteCrdtSchema.KEY_REMINDER_JSON,
                        reminderJson.encodeToString(NoteReminder.serializer(), block.reminder)
                    )
                } else {
                    tx.setNull(blockObj, NoteCrdtSchema.KEY_REMINDER_JSON)
                }
                val reactionsListObj = tx.set(blockObj, NoteCrdtSchema.KEY_REACTIONS, ObjectType.LIST)
                block.reactions.forEachIndexed { idx, emoji ->
                    tx.insert(reactionsListObj, idx.toLong(), emoji)
                }
                val nestedListObj = tx.set(blockObj, NoteCrdtSchema.KEY_BLOCKS, ObjectType.LIST)
                block.blocks.forEachIndexed { idx, child ->
                    val childMapObj = tx.insert(nestedListObj, idx.toLong(), ObjectType.MAP)
                    writeBlock(tx, childMapObj, child)
                }
            }
        }
    }

    fun writeTextAndSpans(
        tx: Transaction,
        textObj: ObjectId,
        text: String,
        spans: List<NoteTextSpan>
    ) {
        if (text.isNotEmpty()) {
            tx.spliceText(textObj, 0L, 0L, text)
        }
        if (spans.isEmpty() || text.isEmpty()) return

        for (span in spans) {
            val start = span.start.coerceIn(0, text.length).toLong()
            val end = span.end.coerceIn(0, text.length).toLong()
            if (start >= end) continue
            if (span.bold) {
                tx.mark(textObj, start, end, NoteCrdtSchema.MARK_BOLD, true, ExpandMark.AFTER)
            }
            if (span.italic) {
                tx.mark(textObj, start, end, NoteCrdtSchema.MARK_ITALIC, true, ExpandMark.AFTER)
            }
            if (span.underline) {
                tx.mark(textObj, start, end, NoteCrdtSchema.MARK_UNDERLINE, true, ExpandMark.AFTER)
            }
        }
    }

    fun project(read: Read): NoteCrdtProjection {
        val (title, titleSpans) = readTextAndSpans(read, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE)
        val titleStyle = readTextStyle(read, ObjectId.ROOT, NoteCrdtSchema.KEY_TITLE_STYLE)
        val contentStyle = readTextStyle(read, ObjectId.ROOT, NoteCrdtSchema.KEY_CONTENT_STYLE)
        val backgroundColor = readString(read, ObjectId.ROOT, NoteCrdtSchema.KEY_BACKGROUND_COLOR)
            ?: NoteCrdtSchema.DEFAULT_BACKGROUND_COLOR
        val blocks = readBlocksList(read, ObjectId.ROOT, NoteCrdtSchema.KEY_BLOCKS)

        return NoteCrdtProjection(
            title = title,
            titleSpans = titleSpans,
            titleStyle = titleStyle,
            contentStyle = contentStyle,
            backgroundColor = backgroundColor,
            blocks = blocks
        )
    }

    internal fun readBlock(read: Read, blockObj: ObjectId): NoteBlock? {
        val id = readString(read, blockObj, NoteCrdtSchema.KEY_ID) ?: return null
        val type = readString(read, blockObj, NoteCrdtSchema.KEY_TYPE) ?: return null
        return when (type) {
            NoteCrdtSchema.TYPE_TEXT -> {
                val (text, spans) = readTextAndSpans(read, blockObj, NoteCrdtSchema.KEY_TEXT)
                val heading = readHeading(read, blockObj)
                NoteBlock.Text(
                    id = id,
                    text = text,
                    heading = heading,
                    spans = spans
                )
            }

            NoteCrdtSchema.TYPE_CHECKBOX -> {
                val (label, spans) = readTextAndSpans(read, blockObj, NoteCrdtSchema.KEY_TEXT)
                val heading = readHeading(read, blockObj)
                val checked = readBoolean(read, blockObj, NoteCrdtSchema.KEY_CHECKED) ?: false
                NoteBlock.Checkbox(
                    id = id,
                    checked = checked,
                    label = label,
                    heading = heading,
                    spans = spans
                )
            }

            NoteCrdtSchema.TYPE_IMAGE -> {
                val uri = readString(read, blockObj, NoteCrdtSchema.KEY_URI) ?: ""
                NoteBlock.Image(
                    id = id,
                    uri = uri
                )
            }

            NoteCrdtSchema.TYPE_AUDIO -> {
                val uri = readString(read, blockObj, NoteCrdtSchema.KEY_URI) ?: ""
                val durationMs = readLong(read, blockObj, NoteCrdtSchema.KEY_DURATION_MS) ?: 0L
                val title = readString(read, blockObj, NoteCrdtSchema.KEY_TITLE) ?: ""
                NoteBlock.Audio(
                    id = id,
                    uri = uri,
                    durationMs = durationMs,
                    title = title
                )
            }

            NoteCrdtSchema.TYPE_MODEL_BOX -> {
                val (title, titleSpans) = readTextAndSpans(read, blockObj, NoteCrdtSchema.KEY_TEXT)
                val titleHeading = readHeading(read, blockObj)
                val panelType = readPanelType(read, blockObj)
                val backgroundColor = readNullableString(read, blockObj, NoteCrdtSchema.KEY_BACKGROUND_COLOR)
                val pinned = readBoolean(read, blockObj, NoteCrdtSchema.KEY_PINNED) ?: false
                val showProgress = readBoolean(read, blockObj, NoteCrdtSchema.KEY_SHOW_PROGRESS) ?: false
                val reminder = readNullableString(read, blockObj, NoteCrdtSchema.KEY_REMINDER_JSON)
                    ?.let { raw -> runCatching { reminderJson.decodeFromString(NoteReminder.serializer(), raw) }.getOrNull() }
                val reactions = readStringList(read, blockObj, NoteCrdtSchema.KEY_REACTIONS)
                val children = readBlocksList(read, blockObj, NoteCrdtSchema.KEY_BLOCKS)
                NoteBlock.ModelBox(
                    id = id,
                    title = title,
                    titleHeading = titleHeading,
                    titleSpans = titleSpans,
                    type = panelType,
                    backgroundColor = backgroundColor,
                    reactions = reactions,
                    pinned = pinned,
                    showProgress = showProgress,
                    reminder = reminder,
                    blocks = children
                )
            }

            else -> null
        }
    }

    private fun readStringList(read: Read, parentObj: ObjectId, key: String): List<String> {
        val listVal = read.get(parentObj, key).orElse(null) as? AmValue.List ?: return emptyList()
        val items = read.listItems(listVal.id).orElse(null) ?: return emptyList()
        return items.mapNotNull { (it as? AmValue.Str)?.value }
    }

    private fun readBlocksList(read: Read, parentObj: ObjectId, key: String): List<NoteBlock> {
        val listVal = read.get(parentObj, key).orElse(null) as? AmValue.List ?: return emptyList()
        val items = read.listItems(listVal.id).orElse(null) ?: return emptyList()
        val result = ArrayList<NoteBlock>(items.size)
        for (item in items) {
            val mapVal = item as? AmValue.Map ?: continue
            val block = readBlock(read, mapVal.id)
            if (block != null) {
                result.add(block)
            }
        }
        return result
    }

    private fun readTextStyle(read: Read, parentObj: ObjectId, key: String): NoteTextStyle {
        val mapVal = read.get(parentObj, key).orElse(null) as? AmValue.Map ?: return NoteTextStyle()
        val objId = mapVal.id
        val fontSize = readDouble(read, objId, NoteCrdtSchema.KEY_FONT_SIZE)?.toFloat() ?: 16f
        val bold = readBoolean(read, objId, NoteCrdtSchema.KEY_BOLD) ?: false
        val italic = readBoolean(read, objId, NoteCrdtSchema.KEY_ITALIC) ?: false
        val underline = readBoolean(read, objId, NoteCrdtSchema.KEY_UNDERLINE) ?: false
        return NoteTextStyle(
            fontSize = fontSize,
            bold = bold,
            italic = italic,
            underline = underline
        )
    }

    private fun readTextAndSpans(read: Read, parentObj: ObjectId, key: String): Pair<String, List<NoteTextSpan>> {
        val value = read.get(parentObj, key).orElse(null) ?: return "" to emptyList()
        return when (value) {
            is AmValue.Text -> {
                val text = read.text(value.id).orElse("")
                val spans = marksToSpans(text.length, read.marks(value.id))
                text to spans
            }
            is AmValue.Str -> value.value to emptyList()
            else -> "" to emptyList()
        }
    }

    internal fun marksToSpans(textLength: Int, marks: List<Mark>): List<NoteTextSpan> {
        if (textLength <= 0 || marks.isEmpty()) return emptyList()

        val bold = BooleanArray(textLength)
        val italic = BooleanArray(textLength)
        val underline = BooleanArray(textLength)

        for (mark in marks) {
            val enabled = (mark.value as? AmValue.Bool)?.value == true
            if (!enabled) continue
            val start = mark.start.toInt().coerceIn(0, textLength)
            val end = mark.end.toInt().coerceIn(0, textLength)
            if (start >= end) continue

            val target = when (mark.name) {
                NoteCrdtSchema.MARK_BOLD -> bold
                NoteCrdtSchema.MARK_ITALIC -> italic
                NoteCrdtSchema.MARK_UNDERLINE -> underline
                else -> null
            } ?: continue

            for (i in start until end) {
                target[i] = true
            }
        }

        val spans = mutableListOf<NoteTextSpan>()
        var index = 0
        while (index < textLength) {
            val b = bold[index]
            val it = italic[index]
            val u = underline[index]
            var end = index + 1
            while (end < textLength && bold[end] == b && italic[end] == it && underline[end] == u) {
                end++
            }
            if (b || it || u) {
                spans.add(
                    NoteTextSpan(
                        start = index,
                        end = end,
                        bold = b,
                        italic = it,
                        underline = u
                    )
                )
            }
            index = end
        }
        return spans
    }

    private fun readHeading(read: Read, blockObj: ObjectId): NoteHeading {
        val raw = readString(read, blockObj, NoteCrdtSchema.KEY_HEADING) ?: return NoteHeading.Normal
        return NoteHeading.entries.firstOrNull { it.name == raw } ?: NoteHeading.Normal
    }

    private fun readPanelType(read: Read, blockObj: ObjectId): NotePanelType {
        val raw = readString(read, blockObj, NoteCrdtSchema.KEY_PANEL_TYPE) ?: return NotePanelType.Inherit
        return NotePanelType.entries.firstOrNull { it.name == raw } ?: NotePanelType.Inherit
    }

    internal fun readString(read: Read, objId: ObjectId, key: String): String? {
        return (read.get(objId, key).orElse(null) as? AmValue.Str)?.value
    }

    private fun readLong(read: Read, objId: ObjectId, key: String): Long? {
        return when (val v = read.get(objId, key).orElse(null)) {
            is AmValue.F64 -> v.value.toLong()
            is AmValue.Int -> v.value
            is AmValue.UInt -> v.value
            else -> null
        }
    }

    private fun readNullableString(read: Read, objId: ObjectId, key: String): String? {
        return when (val v = read.get(objId, key).orElse(null)) {
            is AmValue.Str -> v.value
            is AmValue.Null, null -> null
            else -> null
        }
    }

    private fun readBoolean(read: Read, objId: ObjectId, key: String): Boolean? {
        return (read.get(objId, key).orElse(null) as? AmValue.Bool)?.value
    }

    private fun readDouble(read: Read, objId: ObjectId, key: String): Double? {
        return when (val v = read.get(objId, key).orElse(null)) {
            is AmValue.F64 -> v.value
            is AmValue.Int -> v.value.toDouble()
            else -> null
        }
    }
}