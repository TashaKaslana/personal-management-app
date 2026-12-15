package com.example.personal_management_app.ui.components.note

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CopyAll
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.compose.SubcomposeAsyncImage
import com.example.personal_management_app.data.crdt.NoteCaretOverride
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.media.AudioPlaybackState
import com.example.personal_management_app.ui.components.reminder.label
import com.example.personal_management_app.utils.toComposeColor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
enum class NotePanelType(val label: String) {
    Inherit("Inherit"),
    Plain("Box"),
    Callout("Callout"),
    Quote("Quote")
}

val notePanelTypes = listOf(
    NotePanelType.Inherit,
    NotePanelType.Plain,
    NotePanelType.Callout,
    NotePanelType.Quote
)

@Serializable
sealed class NoteBlock {
    abstract val id: String

    @Serializable
    @SerialName("Text")
    data class Text(
        override val id: String,
        val text: String,
        val heading: NoteHeading = NoteHeading.Normal,
        val spans: List<NoteTextSpan> = emptyList()
    ) : NoteBlock()

    @Serializable
    @SerialName("Checkbox")
    data class Checkbox(
        override val id: String,
        val checked: Boolean,
        val label: String,
        val heading: NoteHeading = NoteHeading.Normal,
        val spans: List<NoteTextSpan> = emptyList()
    ) : NoteBlock()

    @Serializable
    @SerialName("Image")
    data class Image(
        override val id: String,
        val uri: String
    ) : NoteBlock()

    @Serializable
    @SerialName("Audio")
    data class Audio(
        override val id: String,
        val uri: String,
        val durationMs: Long = 0L,
        val title: String = ""
    ) : NoteBlock()

    @Serializable
    @SerialName("ModelBox")
    data class ModelBox(
        override val id: String,
        val title: String = "",
        val titleHeading: NoteHeading = NoteHeading.Normal,
        val titleSpans: List<NoteTextSpan> = emptyList(),
        @SerialName("panelType")
        val type: NotePanelType = NotePanelType.Inherit,
        val backgroundColor: String? = null,
        val reactions: List<String> = emptyList(),
        val pinned: Boolean = false,
        val showProgress: Boolean = false,
        val reminder: NoteReminder? = null,
        val blocks: List<NoteBlock> = emptyList()
    ) : NoteBlock()
}

/** Tính số lượng checkbox đã hoàn thành / tổng số checkbox bên trong Panel. */
fun NoteBlock.ModelBox.checklistStats(): Pair<Int, Int> {
    val checkboxes = blocks.flatMap { it.flattenBlocks() }.filterIsInstance<NoteBlock.Checkbox>()
    val completed = checkboxes.count { it.checked }
    return completed to checkboxes.size
}

/** Blocks of a panel, depth first, so the panel itself is followed by its own children. */
fun NoteBlock.flattenBlocks(): List<NoteBlock> = when (this) {
    is NoteBlock.ModelBox -> listOf(this) + blocks.flatMap { it.flattenBlocks() }
    else -> listOf(this)
}

/** Searches this block and, when it is a panel, everything nested inside it. */
fun NoteBlock.findBlock(id: String): NoteBlock? {
    if (this.id == id) return this
    if (this is NoteBlock.ModelBox) {
        blocks.forEach { child ->
            val found = child.findBlock(id)
            if (found != null) return found
        }
    }
    return null
}

fun NoteBlock.containsBlock(id: String): Boolean = findBlock(id) != null

fun List<NoteBlock>.flattenBlocks(): List<NoteBlock> = flatMap { it.flattenBlocks() }

fun NoteBlock.ModelBox.effectiveBackground(parentBackground: String): String =
    backgroundColor ?: parentBackground

/** True when the panel draws no chrome and shows the parent background through it. */
val NoteBlock.ModelBox.isTransparent: Boolean
    get() = type == NotePanelType.Inherit && backgroundColor == null

fun newNoteBlockId(): String = UUID.randomUUID().toString().take(8)

@Serializable
data class NoteContentDocument(
    val version: Int,
    val titleSpans: List<NoteTextSpan> = emptyList(),
    val blocks: List<NoteBlock> = emptyList()
)

private val noteContentJson = Json {
    ignoreUnknownKeys = true
}

fun saveNoteContent(
    blocks: List<NoteBlock>,
    titleSpans: List<NoteTextSpan> = emptyList()
): String {
    val document = NoteContentDocument(
        version = 2,
        titleSpans = titleSpans,
        blocks = blocks
    )
    return noteContentJson.encodeToString(NoteContentDocument.serializer(), document)
}

fun loadTitleSpans(content: String): List<NoteTextSpan> {
    val document = runCatching {
        noteContentJson.decodeFromString(NoteContentDocument.serializer(), content)
    }.getOrNull()
    return document?.titleSpans ?: emptyList()
}

fun loadNoteContent(content: String): List<NoteBlock> {
    if (content.isBlank()) {
        return listOf(NoteBlock.Text(newNoteBlockId(), ""))
    }
    val document = runCatching {
        noteContentJson.decodeFromString(NoteContentDocument.serializer(), content)
    }.getOrNull()
    return document?.blocks?.ifEmpty { null }
        ?: listOf(NoteBlock.Text(newNoteBlockId(), content))
}

@Composable
fun NoteContentPreview(
    content: String,
    modifier: Modifier = Modifier,
    maxBlocks: Int = 4,
    contentColor: Color = Color.DarkGray
) {
    val blocks = loadNoteContent(content)
    val textStyle = TextStyle(
        fontSize = 12.sp,
        color = contentColor
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        NoteBlocksPreview(blocks, textStyle, maxBlocks, depth = 0)

        if (blocks.size > maxBlocks) {
            Text(text = "...", color = contentColor)
        }
    }
}

@Composable
private fun NoteBlocksPreview(
    blocks: List<NoteBlock>,
    textStyle: TextStyle,
    maxBlocks: Int,
    depth: Int
) {
    blocks.take(maxBlocks).forEach { block ->
        when (block) {
            is NoteBlock.Text -> {
                if (block.text.isNotBlank()) {
                    Text(
                        text = buildStyledText(
                            block.text,
                            block.spans
                        ),
                        style = textStyle.forPreview(block.heading),
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            is NoteBlock.Checkbox -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (block.checked) {
                            Icons.Filled.CheckBox
                        } else {
                            Icons.Filled.CheckBoxOutlineBlank
                        },
                        contentDescription = null,
                        tint = textStyle.color,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    Text(
                        text = buildStyledText(
                            block.label,
                            block.spans
                        ),
                        style = textStyle.forPreview(block.heading),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            is NoteBlock.Image -> NoteImageBlock(
                uri = block.uri,
                maxHeight = 96.dp
            )

            is NoteBlock.Audio -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = textStyle.color,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = block.title.ifBlank { "Âm thanh (${formatAudioDuration(block.durationMs)})" },
                    style = textStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            is NoteBlock.ModelBox -> NotePanelPreview(block, textStyle, depth)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotePanelPreview(
    block: NoteBlock.ModelBox,
    textStyle: TextStyle,
    depth: Int
) {
    val transparent = block.isTransparent
    val containerColor = when {
        transparent -> Color.Transparent
        block.backgroundColor != null -> block.backgroundColor.toComposeColor()
        else -> Color.White.copy(alpha = 0.5f)
    }
    val innerColor = block.backgroundColor?.let {
        noteContentColor(
            it
        )
    } ?: textStyle.color
    val innerStyle = textStyle.copy(
        color = innerColor,
        fontStyle = if (block.type == NotePanelType.Quote) FontStyle.Italic else textStyle.fontStyle
    )
    val (doneCount, totalCount) = block.checklistStats()
    val progressPercent = if (totalCount > 0) (doneCount * 100) / totalCount else 0

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor, RoundedCornerShape(10.dp))
            .border(
                width = 1.dp,
                color = Color.Gray.copy(alpha = 0.25f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(8.dp)
    ) {
        if (block.pinned || block.reminder != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (block.pinned) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bookmark,
                            contentDescription = "Đã đánh dấu",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = "Đã đánh dấu",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                block.reminder?.let { rem ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = "Nhắc nhở",
                            tint = innerColor.copy(alpha = 0.75f),
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = rem.label(),
                            fontSize = 10.sp,
                            color = innerColor.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        if (block.title.isNotBlank()) {
            Text(
                text = buildStyledText(
                    block.title,
                    block.titleSpans
                ),
                style = innerStyle.copy(fontWeight = FontWeight.SemiBold)
                    .forPreview(block.titleHeading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (block.showProgress) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                LinearProgressIndicator(
                    progress = { if (totalCount > 0) doneCount.toFloat() / totalCount.toFloat() else 0f },
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
                Text(
                    text = "$progressPercent%",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = innerColor.copy(alpha = 0.8f)
                )
            }
        }
        if (depth < 1) {
            NoteBlocksPreview(block.blocks, innerStyle, maxBlocks = 2, depth = depth + 1)
        }
        if (block.reactions.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                block.reactions.forEach { emoji ->
                    Text(
                        text = emoji,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

/**
- Draws one level of blocks. A panel calls this again with its own children.
- Callbacks stay the same at every depth; the ViewModel finds the block by id.
- [parentBackground] is what a panel inherits when its own background is null.
 */
@Composable
fun NoteRenderer(
    blocks: List<NoteBlock>,
    textStyle: TextStyle,
    parentBackground: String,
    onTextChange: (String, String, Int, Int) -> Unit,
    onCheckboxChecked: (String, Boolean) -> Unit,
    onCheckboxLabelChange: (String, String, Int, Int) -> Unit,
    onModelTitleChange: (String, String, Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    pendingPanelFocusId: String? = null,
    focusedPanelId: String? = null,
    onPanelFocusConsumed: () -> Unit = {},
    readOnly: Boolean = false,
    caretOverride: NoteCaretOverride? = null,
    onCompositionChanged: (Boolean) -> Unit = {},
    activeCollaborators: List<CollaboratorPresence> = emptyList(),
    audioPlaybackState: AudioPlaybackState = AudioPlaybackState(),
    onToggleAudio: (String) -> Unit = {},
    onSeekAudio: (String, Long) -> Unit = { _, _ -> },
    onPanelChangeType: (String, NotePanelType) -> Unit = { _, _ -> },
    onPanelChangeColorClick: (String) -> Unit = {},
    onPanelResetBackground: (String) -> Unit = {},
    onPanelToggleReaction: (String, String) -> Unit = { _, _ -> },
    onPanelTogglePin: (String) -> Unit = {},
    onPanelToggleProgress: (String) -> Unit = {},
    onPanelReminderClick: (String) -> Unit = {},
    onPanelDuplicate: (String) -> Unit = {},
    onPanelMoveUp: (String) -> Unit = {},
    onPanelMoveDown: (String) -> Unit = {},
    onPanelDelete: (String) -> Unit = {}
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is NoteBlock.Text -> {
                    val overrideRange = if (
                        caretOverride != null &&
                        caretOverride.target == NoteStyleTarget.Text &&
                        caretOverride.blockId == block.id
                    ) {
                        TextRange(caretOverride.start, caretOverride.end)
                    } else null
                    val blockCursors = remember(activeCollaborators, block.id) {
                        activeCollaborators.remoteCursorsFor(NoteStyleTarget.Text, block.id)
                    }
                    NoteStyledField(
                        text = block.text,
                        spans = block.spans,
                        style = textStyle.withHeading(block.heading),
                        onEdit = { text, start, end ->
                            onTextChange(block.id, text, start, end)
                        },
                        fieldKey = block.id,
                        readOnly = readOnly,
                        selectionOverride = overrideRange,
                        selectionOverrideRevision = caretOverride?.revision ?: 0L,
                        onCompositionChanged = onCompositionChanged,
                        remoteCursors = blockCursors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is NoteBlock.Checkbox -> {
                    val overrideRange = if (
                        caretOverride != null &&
                        caretOverride.target == NoteStyleTarget.Checkbox &&
                        caretOverride.blockId == block.id
                    ) {
                        TextRange(caretOverride.start, caretOverride.end)
                    } else null
                    val blockCursors = remember(activeCollaborators, block.id) {
                        activeCollaborators.remoteCursorsFor(NoteStyleTarget.Checkbox, block.id)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = block.checked,
                            onCheckedChange = if (readOnly) null else {
                                { onCheckboxChecked(block.id, it) }
                            },
                            enabled = !readOnly
                        )
                        NoteStyledField(
                            text = block.label,
                            spans = block.spans,
                            style = textStyle.withHeading(block.heading),
                            onEdit = { label, start, end ->
                                onCheckboxLabelChange(block.id, label, start, end)
                            },
                            fieldKey = block.id,
                            readOnly = readOnly,
                            selectionOverride = overrideRange,
                            selectionOverrideRevision = caretOverride?.revision ?: 0L,
                            onCompositionChanged = onCompositionChanged,
                            remoteCursors = blockCursors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is NoteBlock.Image -> NoteImageBlock(uri = block.uri)

                is NoteBlock.Audio -> NoteAudioBlock(
                    block = block,
                    playbackState = audioPlaybackState,
                    onTogglePlay = { onToggleAudio(block.uri) },
                    onSeekTo = { positionMs -> onSeekAudio(block.uri, positionMs) }
                )

                is NoteBlock.ModelBox -> {
                    val panelTitleOverride = if (
                        caretOverride != null &&
                        caretOverride.target == NoteStyleTarget.PanelTitle &&
                        caretOverride.blockId == block.id
                    ) {
                        TextRange(caretOverride.start, caretOverride.end)
                    } else null
                    val panelTitleCursors = remember(activeCollaborators, block.id) {
                        activeCollaborators.remoteCursorsFor(NoteStyleTarget.PanelTitle, block.id)
                    }
                    NotePanel(
                        block = block,
                        textStyle = textStyle,
                        parentBackground = parentBackground,
                        focused = !readOnly && focusedPanelId == block.id,
                        autoFocusTitle = !readOnly && pendingPanelFocusId == block.id,
                        canMoveUp = index > 0,
                        canMoveDown = index < blocks.lastIndex,
                        onTitleFocusConsumed = onPanelFocusConsumed,
                        readOnly = readOnly,
                        titleSelectionOverride = panelTitleOverride,
                        titleSelectionOverrideRevision = caretOverride?.revision ?: 0L,
                        onTitleCompositionChanged = onCompositionChanged,
                        titleRemoteCursors = panelTitleCursors,
                        onTitleEdit = { title, start, end ->
                            onModelTitleChange(block.id, title, start, end)
                        },
                        onChangeType = { newType -> onPanelChangeType(block.id, newType) },
                        onChangeColorClick = { onPanelChangeColorClick(block.id) },
                        onResetBackgroundClick = { onPanelResetBackground(block.id) },
                        onToggleReaction = { emoji -> onPanelToggleReaction(block.id, emoji) },
                        onTogglePin = { onPanelTogglePin(block.id) },
                        onToggleProgress = { onPanelToggleProgress(block.id) },
                        onReminderClick = { onPanelReminderClick(block.id) },
                        onDuplicateClick = { onPanelDuplicate(block.id) },
                        onMoveUpClick = { onPanelMoveUp(block.id) },
                        onMoveDownClick = { onPanelMoveDown(block.id) },
                        onDeleteClick = { onPanelDelete(block.id) }
                    ) { panelStyle ->
                        // Nested level: style and background come from this panel, not the note.
                        NoteRenderer(
                            blocks = block.blocks,
                            textStyle = panelStyle,
                            parentBackground = block.effectiveBackground(parentBackground),
                            onTextChange = onTextChange,
                            onCheckboxChecked = onCheckboxChecked,
                            onCheckboxLabelChange = onCheckboxLabelChange,
                            onModelTitleChange = onModelTitleChange,
                            pendingPanelFocusId = pendingPanelFocusId,
                            focusedPanelId = focusedPanelId,
                            onPanelFocusConsumed = onPanelFocusConsumed,
                            readOnly = readOnly,
                            caretOverride = caretOverride,
                            onCompositionChanged = onCompositionChanged,
                            activeCollaborators = activeCollaborators,
                            audioPlaybackState = audioPlaybackState,
                            onToggleAudio = onToggleAudio,
                            onSeekAudio = onSeekAudio,
                            onPanelChangeType = onPanelChangeType,
                            onPanelChangeColorClick = onPanelChangeColorClick,
                            onPanelResetBackground = onPanelResetBackground,
                            onPanelToggleReaction = onPanelToggleReaction,
                            onPanelTogglePin = onPanelTogglePin,
                            onPanelToggleProgress = onPanelToggleProgress,
                            onPanelReminderClick = onPanelReminderClick,
                            onPanelDuplicate = onPanelDuplicate,
                            onPanelMoveUp = onPanelMoveUp,
                            onPanelMoveDown = onPanelMoveDown,
                            onPanelDelete = onPanelDelete
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotePanel(
    block: NoteBlock.ModelBox,
    textStyle: TextStyle,
    parentBackground: String,
    focused: Boolean,
    autoFocusTitle: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onTitleFocusConsumed: () -> Unit,
    onTitleEdit: (String, Int, Int) -> Unit,
    onChangeType: (NotePanelType) -> Unit = {},
    onChangeColorClick: () -> Unit = {},
    onResetBackgroundClick: () -> Unit = {},
    onToggleReaction: (String) -> Unit = {},
    onTogglePin: () -> Unit = {},
    onToggleProgress: () -> Unit = {},
    onReminderClick: () -> Unit = {},
    onDuplicateClick: () -> Unit = {},
    onMoveUpClick: () -> Unit = {},
    onMoveDownClick: () -> Unit = {},
    onDeleteClick: () -> Unit = {},
    readOnly: Boolean = false,
    titleSelectionOverride: TextRange? = null,
    titleSelectionOverrideRevision: Long = 0L,
    onTitleCompositionChanged: (Boolean) -> Unit = {},
    titleRemoteCursors: List<RemoteCursor> = emptyList(),
    content: @Composable (TextStyle) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val density = LocalDensity.current
    val decorated = block.type != NotePanelType.Inherit
    val accentColor = when (block.type) {
        NotePanelType.Callout -> MaterialTheme.colorScheme.primary
        NotePanelType.Quote -> Color(0xFF9E9E9E)
        else -> null
    }
    val innerContentColor = noteContentColor(block.effectiveBackground(parentBackground))
    val panelStyle = textStyle.copy(
        color = innerContentColor,
        fontStyle = if (block.type == NotePanelType.Quote) FontStyle.Italic else textStyle.fontStyle
    )
    val focusRequester = remember(block.id) { FocusRequester() }
    var showTypeDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showEmojiPickerDialog by remember { mutableStateOf(false) }

    val quickEmojis = listOf("💯", "👍", "👎", "❤️")
    val allEmojis = listOf("💯", "👍", "👎", "❤️", "🔥", "⭐", "✅", "💡", "📌", "🎉", "⚠️", "❓")

    val (doneCount, totalCount) = block.checklistStats()
    val progressFraction = if (totalCount > 0) doneCount.toFloat() / totalCount.toFloat() else 0f
    val progressPercent = if (totalCount > 0) (doneCount * 100) / totalCount else 0

    fun copyPanelContent() {
        val lines = buildList {
            if (block.title.isNotBlank()) add(block.title.trim())
            block.blocks.forEach { child ->
                when (child) {
                    is NoteBlock.Text -> if (child.text.isNotBlank()) add(child.text.trim())
                    is NoteBlock.Checkbox -> if (child.label.isNotBlank()) {
                        add("${if (child.checked) "☑" else "☐"} ${child.label.trim()}")
                    }
                    else -> Unit
                }
            }
        }
        val textToCopy = lines.joinToString("\n")
        clipboardManager.setText(AnnotatedString(textToCopy))
        Toast.makeText(context, "Đã sao chép nội dung panel", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(autoFocusTitle) {
        if (autoFocusTitle) {
            focusRequester.requestFocus()
            onTitleFocusConsumed()
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        // 1. Khung Panel luôn có border mảnh & padding 12.dp mặc định cho nội dung bên trong
        NoteThemedSurface(
            background = block.effectiveBackground(parentBackground),
            shape = RoundedCornerShape(if (decorated) 12.dp else 10.dp),
            transparent = block.isTransparent,
            border = when {
                focused -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                else -> BorderStroke(1.dp, Color.Gray.copy(alpha = 0.25f))
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (accentColor != null) Modifier.height(IntrinsicSize.Min) else Modifier
                    )
            ) {
                if (accentColor != null) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(accentColor)
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(12.dp)
                ) {
                    if (block.pinned || block.reminder != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (block.pinned) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Bookmark,
                                        contentDescription = "Đã đánh dấu",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Đã đánh dấu",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            block.reminder?.let { reminder ->
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(enabled = !readOnly) { onReminderClick() }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.NotificationsActive,
                                            contentDescription = "Nhắc nhở panel",
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = reminder.label(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Ô đặt tên Panel (hiển thị placeholder rõ ràng khi chưa đặt tên)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (block.title.isEmpty() && !readOnly) {
                            Text(
                                text = "Tên panel...",
                                style = panelStyle.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = innerContentColor.copy(alpha = 0.45f)
                                ).withHeading(block.titleHeading)
                            )
                        }
                        NoteStyledField(
                            text = block.title,
                            spans = block.titleSpans,
                            style = panelStyle.copy(fontWeight = FontWeight.SemiBold)
                                .withHeading(block.titleHeading),
                            onEdit = onTitleEdit,
                            fieldKey = block.id + ":title",
                            focusRequester = focusRequester,
                            readOnly = readOnly,
                            selectionOverride = titleSelectionOverride,
                            selectionOverrideRevision = titleSelectionOverrideRevision,
                            onCompositionChanged = onTitleCompositionChanged,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Thanh hiển thị tiến độ % hoàn thành theo checklist
                    if (block.showProgress) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                            Text(
                                text = if (totalCount > 0) "$progressPercent% ($doneCount/$totalCount)" else "0%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = innerContentColor.copy(alpha = 0.8f)
                            )
                        }
                    }

                    content(panelStyle)

                    if (block.reactions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            block.reactions.forEach { emoji ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !readOnly) {
                                            onToggleReaction(emoji)
                                        }
                                ) {
                                    Text(
                                        text = "$emoji 1",
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (!readOnly) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { showEmojiPickerDialog = true }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AddReaction,
                                        contentDescription = "Thêm biểu cảm",
                                        modifier = Modifier
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                            .size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Popup thanh hành động bay lơ lửng PHÍA TRÊN đường viền khung Panel
        if (focused) {
            val popupOffset = with(density) {
                IntOffset(
                    x = (-8).dp.roundToPx(),
                    y = (-34).dp.roundToPx()
                )
            }
            Popup(
                alignment = Alignment.TopEnd,
                offset = popupOffset,
                properties = PopupProperties(focusable = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shadowElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        IconButton(
                            onClick = { showEmojiPickerDialog = true },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddReaction,
                                contentDescription = "Thêm biểu cảm",
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        IconButton(
                            onClick = { showTypeDialog = true },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Dashboard,
                                contentDescription = "Đổi kiểu panel",
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        IconButton(
                            onClick = onChangeColorClick,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = "Đổi màu nền",
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        IconButton(
                            onClick = { copyPanelContent() },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Sao chép nội dung",
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreHoriz,
                                    contentDescription = "Tùy chọn khác",
                                    modifier = Modifier.size(15.dp)
                                )
                            }

                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                modifier = Modifier.width(245.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    quickEmojis.forEach { emoji ->
                                        val isSelected = block.reactions.contains(emoji)
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    showMoreMenu = false
                                                    onToggleReaction(emoji)
                                                }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(text = emoji, fontSize = 18.sp)
                                            }
                                        }
                                    }
                                }

                                DropdownMenuItem(
                                    text = { Text("Thêm Biểu Cảm") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.AddReaction,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showEmojiPickerDialog = true
                                    }
                                )

                                HorizontalDivider()

                                DropdownMenuItem(
                                    text = { Text("Đổi kiểu (${block.type.label})") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Dashboard,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showTypeDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Đổi màu nền") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Palette,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onChangeColorClick()
                                    }
                                )
                                if (block.backgroundColor != null) {
                                    DropdownMenuItem(
                                        text = { Text("Kế thừa màu ghi chú") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onResetBackgroundClick()
                                        }
                                    )
                                }

                                HorizontalDivider()

                                DropdownMenuItem(
                                    text = {
                                        Text(if (block.showProgress) "Ẩn Tiến Độ %" else "Hiển Thị Tiến Độ %")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Percent,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onToggleProgress()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (block.pinned) "Bỏ Đánh Dấu Panel" else "Đánh Dấu Panel")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (block.pinned) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        val nextPinned = !block.pinned
                                        onTogglePin()
                                        Toast.makeText(
                                            context,
                                            if (nextPinned) "Đã đánh dấu panel" else "Đã bỏ đánh dấu",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (block.reminder != null) "Sửa Nhắc Nhở Panel"
                                            else "Tạo Thông Báo Nhắc Nhở"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (block.reminder != null) Icons.Filled.NotificationsActive
                                            else Icons.Filled.NotificationsNone,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onReminderClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Sao Chép Nội Dung") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        copyPanelContent()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Nhân Bản Panel") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.CopyAll,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onDuplicateClick()
                                    }
                                )
                                if (canMoveUp) {
                                    DropdownMenuItem(
                                        text = { Text("Di Chuyển Lên Trên") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.ArrowUpward,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onMoveUpClick()
                                        }
                                    )
                                }
                                if (canMoveDown) {
                                    DropdownMenuItem(
                                        text = { Text("Di Chuyển Xuống Dưới") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.ArrowDownward,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onMoveDownClick()
                                        }
                                    )
                                }

                                HorizontalDivider()

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Xoá Panel",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onDeleteClick()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTypeDialog) {
        NotePanelTypeDialog(
            selected = block.type,
            onSelect = { onChangeType(it) },
            onDismiss = { showTypeDialog = false }
        )
    }

    if (showEmojiPickerDialog) {
        AlertDialog(
            onDismissRequest = { showEmojiPickerDialog = false },
            title = { Text("Chọn biểu cảm cho panel") },
            text = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    allEmojis.forEach { emoji ->
                        val selected = block.reactions.contains(emoji)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = if (selected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onToggleReaction(emoji)
                                    showEmojiPickerDialog = false
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = emoji, fontSize = 22.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showEmojiPickerDialog = false }) {
                    Text("Đóng")
                }
            }
        )
    }
}

@Composable
private fun NoteImageBlock(
    uri: String,
    maxHeight: Dp = 240.dp
) {
    if (uri.isBlank()) {
        Text(
            text = "Image",
            style = MaterialTheme.typography.bodyMedium
        )
        return
    }

    SubcomposeAsyncImage(
        model = uri,
        contentDescription = "Note image",
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight),
        loading = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
        },
        error = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(Color.Black.copy(alpha = 0.05f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.BrokenImage,
                    contentDescription = "Failed to load image",
                    tint = Color.Gray
                )
            }
        }
    )
}

@Composable
private fun NoteAudioBlock(
    block: NoteBlock.Audio,
    playbackState: AudioPlaybackState,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit
) {
    val isActive = playbackState.activeUri == block.uri
    val isPlaying = isActive && playbackState.isPlaying
    val isBuffering = isActive && playbackState.isBuffering
    val totalDurationMs = if (isActive && playbackState.durationMs > 0L) {
        playbackState.durationMs
    } else {
        block.durationMs
    }
    val positionMs = if (isActive) playbackState.positionMs else 0L
    val sliderFraction = if (totalDurationMs > 0L) {
        (positionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.Black.copy(alpha = 0.06f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                ) {
                    IconButton(onClick = onTogglePlay) {
                        if (isBuffering) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                                tint = Color.White
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    if (block.title.isNotBlank()) {
                        Text(
                            text = block.title,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Slider(
                        value = sliderFraction,
                        onValueChange = { fraction ->
                            if (totalDurationMs > 0L) {
                                onSeekTo((fraction * totalDurationMs).toLong())
                            }
                        },
                        enabled = isActive && totalDurationMs > 0L,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatAudioDuration(positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.DarkGray
                        )
                        Text(
                            text = formatAudioDuration(totalDurationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.DarkGray
                        )
                    }
                }
            }

            if (isActive && !playbackState.error.isNullOrBlank()) {
                Text(
                    text = playbackState.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

internal fun formatAudioDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

/**
- Extracts clean, human-readable plain text from rich-text JSON content.
- Used for notifications, previews, and search indexing without showing raw JSON blocks.
 */
fun getNotePlainText(content: String): String {
    if (content.isBlank()) return ""
    if (!content.trimStart().startsWith("{")) return content.trim()

    val blocks = loadNoteContent(content)
    val texts = mutableListOf<String>()

    fun extract(blockList: List<NoteBlock>) {
        for (block in blockList) {
            when (block) {
                is NoteBlock.Text -> {
                    if (block.text.isNotBlank()) texts.add(block.text.trim())
                }
                is NoteBlock.Checkbox -> {
                    val status = if (block.checked) "☑" else "☐"
                    if (block.label.isNotBlank()) texts.add("$status ${block.label.trim()}")
                }
                is NoteBlock.Image -> {
                    texts.add("[Hình ảnh]")
                }
                is NoteBlock.Audio -> {
                    texts.add(block.title.ifBlank { "[Âm thanh]" })
                }
                is NoteBlock.ModelBox -> {
                    if (block.title.isNotBlank()) texts.add(block.title.trim())
                    extract(block.blocks)
                }
            }
        }
    }

    extract(blocks)
    return texts.joinToString("\n").trim()
}