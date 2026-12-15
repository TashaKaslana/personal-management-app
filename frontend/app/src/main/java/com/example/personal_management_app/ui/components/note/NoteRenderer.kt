package com.example.personal_management_app.ui.components.note

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.SubcomposeAsyncImage
import com.example.personal_management_app.data.crdt.NoteCaretOverride
import com.example.personal_management_app.data.entities.PanelUserMetaEntity
import com.example.personal_management_app.data.media.AudioPlaybackState
import com.example.personal_management_app.data.realtime.CollaboratorPresence
import com.example.personal_management_app.ui.components.reminder.label
import com.example.personal_management_app.ui.components.tag.TagChip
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
        val name: String = DEFAULT_PANEL_NAME,
        val title: String = "",
        val titleHeading: NoteHeading = NoteHeading.Normal,
        val titleSpans: List<NoteTextSpan> = emptyList(),
        @SerialName("panelType")
        val type: NotePanelType = NotePanelType.Inherit,
        val backgroundColor: String? = null,
        val showBorder: Boolean = true,
        val pinned: Boolean = false,
        val showProgress: Boolean = false,
        val blocks: List<NoteBlock> = emptyList()
    ) : NoteBlock()
}

const val DEFAULT_PANEL_NAME = "Panel"

/** Recursively counts `(checkedCount, totalCount)` of all [NoteBlock.Checkbox] descendants. */
fun NoteBlock.ModelBox.checkboxProgress(): Pair<Int, Int> {
    var checked = 0
    var total = 0
    fun walk(list: List<NoteBlock>) {
        for (b in list) {
            when (b) {
                is NoteBlock.Checkbox -> {
                    total++
                    if (b.checked) checked++
                }
                is NoteBlock.ModelBox -> walk(b.blocks)
                else -> Unit
            }
        }
    }
    walk(blocks)
    return checked to total
}

/** Deep-clones a block tree with fresh block IDs (used when duplicating a panel). */
fun NoteBlock.deepCopyWithNewIds(): NoteBlock = when (this) {
    is NoteBlock.Text -> copy(id = newNoteBlockId())
    is NoteBlock.Checkbox -> copy(id = newNoteBlockId())
    is NoteBlock.Image -> copy(id = newNoteBlockId())
    is NoteBlock.Audio -> copy(id = newNoteBlockId())
    is NoteBlock.ModelBox -> copy(
        id = newNoteBlockId(),
        pinned = false,
        blocks = blocks.map { it.deepCopyWithNewIds() }
    )
}

/** Deep-clones this panel with fresh IDs, cleared pin state, and a "(Bản sao)" suffix. */
fun NoteBlock.ModelBox.deepCopyForDuplicate(): NoteBlock.ModelBox {
    val baseName = name.ifBlank { DEFAULT_PANEL_NAME }
    return copy(
        id = newNoteBlockId(),
        name = "$baseName (Bản sao)",
        pinned = false,
        blocks = blocks.map { it.deepCopyWithNewIds() }
    )
}

/** Extracts plain text for this panel and its nested blocks (for clipboard copy or alarm body). */
fun NoteBlock.ModelBox.extractPlainText(): String {
    val lines = mutableListOf<String>()
    if (name.isNotBlank()) lines.add(name.trim())
    if (title.isNotBlank()) lines.add(title.trim())
    fun walk(list: List<NoteBlock>) {
        for (b in list) {
            when (b) {
                is NoteBlock.Text -> if (b.text.isNotBlank()) lines.add(b.text.trim())
                is NoteBlock.Checkbox -> {
                    val mark = if (b.checked) "☑" else "☐"
                    if (b.label.isNotBlank()) lines.add("$mark ${b.label.trim()}")
                }
                is NoteBlock.Image -> lines.add("[Hình ảnh]")
                is NoteBlock.Audio -> lines.add(b.title.ifBlank { "[Âm thanh]" })
                is NoteBlock.ModelBox -> {
                    if (b.name.isNotBlank()) lines.add(b.name.trim())
                    if (b.title.isNotBlank()) lines.add(b.title.trim())
                    walk(b.blocks)
                }
            }
        }
    }
    walk(blocks)
    return lines.joinToString("\n").trim()
}

/** Finds the parent [NoteBlock.ModelBox.id] of [targetBlockId], or null if it is a root block. */
fun List<NoteBlock>.findParentPanelId(targetBlockId: String): String? {
    for (b in this) {
        if (b is NoteBlock.ModelBox) {
            if (b.blocks.any { it.id == targetBlockId }) return b.id
            val nested = b.blocks.findParentPanelId(targetBlockId)
            if (nested != null) return nested
        }
    }
    return null
}

fun List<NoteBlock>.extractPinnedPanels(): List<NoteBlock.ModelBox> =
    flattenBlocks().filterIsInstance<NoteBlock.ModelBox>().filter { it.pinned }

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

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor)
            .then(
                if (transparent) {
                    Modifier
                } else {
                    Modifier.border(
                        width = 1.dp,
                        color = Color.Gray.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            )
            .padding(if (transparent) 0.dp else 8.dp)
    ) {
        if (block.title.isNotBlank()) {
            Text(
                text = buildStyledText(
                    block.title,
                    block.titleSpans
                ),
                style = innerStyle.copy(fontWeight = FontWeight.Medium)
                    .forPreview(block.titleHeading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (depth < 1) {
            NoteBlocksPreview(block.blocks, innerStyle, maxBlocks = 2, depth = depth + 1)
        }
    }
}

/**
 * Draws one level of blocks. A panel calls this again with its own children.
 * Callbacks stay the same at every depth; the ViewModel finds the block by id.
 * [parentBackground] is what a panel inherits when its own background is null.
 */
@Composable
fun NoteRenderer(
    blocks: List<NoteBlock>,
    textStyle: TextStyle,
    parentBackground: String,
    onTextChange: (String, String, Int, Int) -> Unit,
    bodyFocusRevision: Long = 0L,
    onCheckboxChecked: (String, Boolean) -> Unit,
    onCheckboxLabelChange: (String, String, Int, Int) -> Unit,
    onModelTitleChange: (String, String, Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    pendingPanelFocusId: String? = null,
    focusedPanelId: String? = null,
    activePanelId: String? = null,
    pendingScrollToPanelId: String? = null,
    onPendingScrollConsumed: () -> Unit = {},
    panelUserMetaByPanelId: Map<String, PanelUserMetaEntity> = emptyMap(),
    tagColors: Map<String, String> = emptyMap(),
    canEditPersonalPanelMeta: Boolean = false,
    panelCallbacks: NotePanelActionCallbacks = NotePanelActionCallbacks(),
    onPanelFocusConsumed: () -> Unit = {},
    readOnly: Boolean = false,
    caretOverride: NoteCaretOverride? = null,
    onCompositionChanged: (Boolean) -> Unit = {},
    activeCollaborators: List<CollaboratorPresence> = emptyList(),
    audioPlaybackState: AudioPlaybackState = AudioPlaybackState(),
    onToggleAudio: (String) -> Unit = {},
    onSeekAudio: (String, Long) -> Unit = { _, _ -> }
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        blocks.forEach { block ->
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
                    val bodyFocusRequester = remember(block.id) { FocusRequester() }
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
                        focusRequester = bodyFocusRequester,
                        focusRevision = bodyFocusRevision.takeIf { block.id == blocks.filterIsInstance<NoteBlock.Text>().lastOrNull()?.id } ?: 0L,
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
                        active = activePanelId == block.id,
                        autoFocusTitle = !readOnly && pendingPanelFocusId == block.id,
                        scrollIntoView = pendingScrollToPanelId == block.id,
                        onScrollIntoViewConsumed = onPendingScrollConsumed,
                        onTitleFocusConsumed = onPanelFocusConsumed,
                        userMeta = panelUserMetaByPanelId[block.id],
                        tagColors = tagColors,
                        canEditPersonal = canEditPersonalPanelMeta,
                        callbacks = panelCallbacks,
                        readOnly = readOnly,
                        titleSelectionOverride = panelTitleOverride,
                        titleSelectionOverrideRevision = caretOverride?.revision ?: 0L,
                        onTitleCompositionChanged = onCompositionChanged,
                        titleRemoteCursors = panelTitleCursors,
                        onTitleEdit = { title, start, end ->
                            onModelTitleChange(block.id, title, start, end)
                        }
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
                            activePanelId = activePanelId,
                            pendingScrollToPanelId = pendingScrollToPanelId,
                            onPendingScrollConsumed = onPendingScrollConsumed,
                            panelUserMetaByPanelId = panelUserMetaByPanelId,
                            tagColors = tagColors,
                            canEditPersonalPanelMeta = canEditPersonalPanelMeta,
                            panelCallbacks = panelCallbacks,
                            onPanelFocusConsumed = onPanelFocusConsumed,
                            readOnly = readOnly,
                            caretOverride = caretOverride,
                            onCompositionChanged = onCompositionChanged,
                            activeCollaborators = activeCollaborators,
                            audioPlaybackState = audioPlaybackState,
                            onToggleAudio = onToggleAudio,
                            onSeekAudio = onSeekAudio
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotePanel(
    block: NoteBlock.ModelBox,
    textStyle: TextStyle,
    parentBackground: String,
    focused: Boolean,
    active: Boolean,
    autoFocusTitle: Boolean,
    scrollIntoView: Boolean,
    onScrollIntoViewConsumed: () -> Unit,
    onTitleFocusConsumed: () -> Unit,
    userMeta: PanelUserMetaEntity?,
    tagColors: Map<String, String>,
    canEditPersonal: Boolean,
    callbacks: NotePanelActionCallbacks,
    onTitleEdit: (String, Int, Int) -> Unit,
    readOnly: Boolean = false,
    titleSelectionOverride: TextRange? = null,
    titleSelectionOverrideRevision: Long = 0L,
    onTitleCompositionChanged: (Boolean) -> Unit = {},
    titleRemoteCursors: List<RemoteCursor> = emptyList(),
    content: @Composable (TextStyle) -> Unit
) {
    val accentColor = when (block.type) {
        NotePanelType.Callout -> MaterialTheme.colorScheme.primary
        NotePanelType.Quote -> Color(0xFF9E9E9E)
        else -> null
    }
    val innerColor = noteContentColor(block.effectiveBackground(parentBackground))
    val panelStyle = textStyle.copy(
        color = innerColor,
        fontStyle = if (block.type == NotePanelType.Quote) FontStyle.Italic else textStyle.fontStyle
    )
    val focusRequester = remember(block.id) { FocusRequester() }
    val bringIntoViewRequester = remember(block.id) { BringIntoViewRequester() }
    val clickInteraction = remember(block.id) { MutableInteractionSource() }
    val isHighlighted = active || focused
    val canEditShared = !readOnly
    val showFloatingBar = active && (canEditShared || canEditPersonal)

    LaunchedEffect(autoFocusTitle) {
        if (autoFocusTitle) {
            focusRequester.requestFocus()
            onTitleFocusConsumed()
        }
    }

    LaunchedEffect(scrollIntoView) {
        if (scrollIntoView) {
            bringIntoViewRequester.bringIntoView()
            onScrollIntoViewConsumed()
        }
    }

    val borderStroke = when {
        isHighlighted -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
        block.showBorder -> BorderStroke(0.75.dp, innerColor.copy(alpha = 0.2f))
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .bringIntoViewRequester(bringIntoViewRequester)
            .clickable(
                interactionSource = clickInteraction,
                indication = null
            ) {
                callbacks.onSelectPanel(block.id)
            }
    ) {
        NoteThemedSurface(
            background = block.effectiveBackground(parentBackground),
            shape = RoundedCornerShape(10.dp),
            transparent = block.isTransparent,
            border = borderStroke,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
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
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    // Top-left panel name header + pin indicator + optional checkbox progress %
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = block.name.ifBlank { DEFAULT_PANEL_NAME },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = innerColor.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (block.pinned) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Đã ghim",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        if (block.showProgress) {
                            val (checkedCount, totalCount) = remember(block.blocks) {
                                block.checkboxProgress()
                            }
                            PanelCheckboxProgressBadge(
                                checked = checkedCount,
                                total = totalCount,
                                contentColor = innerColor
                            )
                        }
                    }

                    // Personal panel reminder chip (user-scoped)
                    userMeta?.reminder?.let { panelReminder ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable(enabled = canEditPersonal) {
                                callbacks.onRequestReminder(block)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AccessTime,
                                contentDescription = null,
                                tint = innerColor.copy(alpha = 0.75f),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = panelReminder.label(),
                                fontSize = 11.sp,
                                color = innerColor.copy(alpha = 0.78f)
                            )
                        }
                    }

                    // Personal panel tags (user-scoped)
                    val panelTags = userMeta?.tags.orEmpty()
                    if (panelTags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            maxLines = 2
                        ) {
                            panelTags.forEach { tagName ->
                                TagChip(
                                    name = tagName,
                                    color = tagColors[tagName]
                                )
                            }
                        }
                    }

                    NoteStyledField(
                        text = block.title,
                        spans = block.titleSpans,
                        style = panelStyle.copy(fontWeight = FontWeight.Medium)
                            .withHeading(block.titleHeading),
                        onEdit = onTitleEdit,
                        fieldKey = block.id + ":title",
                        focusRequester = focusRequester,
                        readOnly = readOnly,
                        selectionOverride = titleSelectionOverride,
                        selectionOverrideRevision = titleSelectionOverrideRevision,
                        onCompositionChanged = onTitleCompositionChanged,
                        remoteCursors = titleRemoteCursors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    content(panelStyle)
                }
            }
        }

        if (showFloatingBar) {
            NotePanelFloatingActionBar(
                panel = block,
                hasReminder = userMeta?.reminder != null,
                canEditShared = canEditShared,
                canEditPersonal = canEditPersonal,
                callbacks = callbacks,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp)
                    .zIndex(10f)
            )
        }
    }
}

@Composable
private fun NoteImageBlock(
    uri: String,
    maxHeight: Dp = 240.dp
) {
    var showImagePreview by remember(uri) { mutableStateOf(false) }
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
            .heightIn(max = maxHeight)
            .clickable { showImagePreview = true },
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
    if (showImagePreview) {
        AlertDialog(
            onDismissRequest = { showImagePreview = false },
            text = {
                SubcomposeAsyncImage(
                    model = uri,
                    contentDescription = "Note image enlarged",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)
                )
            },
            confirmButton = { TextButton(onClick = { showImagePreview = false }) { Text("Đóng") } }
        )
    }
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
 * Extracts clean, human-readable plain text from rich-text JSON content.
 * Used for notifications, previews, and search indexing without showing raw JSON blocks.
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
                    if (block.name.isNotBlank() && block.name != DEFAULT_PANEL_NAME) texts.add(block.name.trim())
                    if (block.title.isNotBlank()) texts.add(block.title.trim())
                    extract(block.blocks)
                }
            }
        }
    }

    extract(blocks)
    return texts.joinToString("\n").trim()
}
