package com.example.personal_management_app.ui.components.note

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.NotificationAdd
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personal_management_app.data.crdt.NoteCaretOverride
import com.example.personal_management_app.data.local.sync.SyncState
import com.example.personal_management_app.data.realtime.CollaboratorPresence
import com.example.personal_management_app.dtos.NoteEditDto
import com.example.personal_management_app.dtos.toCompose

@Composable
fun NoteCardTextEditor(
    modifier: Modifier = Modifier,
    bodyMinHeight: Dp = 480.dp,
    note: NoteEditDto,
    onTitleUpdate: (String, Int, Int) -> Unit,
    onBodyBlankClick: () -> Unit = {},
    onContentUpdate: (String) -> Unit,
    titleSpans: List<NoteTextSpan> = emptyList(),
    contentColor: Color = Color.Black,
    bodyContent: (@Composable () -> Unit)? = null,
    readOnly: Boolean = false,
    caretOverride: NoteCaretOverride? = null,
    onTitleCompositionChanged: (Boolean) -> Unit = {},
    activeCollaborators: List<CollaboratorPresence> = emptyList(),
) {
    val scrollState = rememberScrollState()
    val blankAreaInteraction = remember { MutableInteractionSource() }
    var bodyState by remember { mutableStateOf(note.content) }
    val titleOverride = if (
        caretOverride != null &&
        caretOverride.target == NoteStyleTarget.Title
    ) {
        TextRange(caretOverride.start, caretOverride.end)
    } else null
    val titleRemoteCursors = remember(activeCollaborators, note.id) {
        activeCollaborators.remoteCursorsFor(NoteStyleTarget.Title, note.id)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .verticalScroll(scrollState)
            .clickable(
                enabled = !readOnly && bodyContent != null,
                interactionSource = blankAreaInteraction,
                indication = null,
                onClick = onBodyBlankClick
            ),
    ) {
        //title
        NoteStyledField(
            text = note.title,
            spans = titleSpans,
            style = note.titleStyle.toCompose().copy(color = contentColor),
            onEdit = onTitleUpdate,
            fieldKey = note.id,
            readOnly = readOnly,
            selectionOverride = titleOverride,
            selectionOverrideRevision = caretOverride?.revision ?: 0L,
            onCompositionChanged = onTitleCompositionChanged,
            remoteCursors = titleRemoteCursors,
            modifier = Modifier.fillMaxWidth()
        )

        if (bodyContent != null) {
            Column(modifier = Modifier.fillMaxWidth().heightIn(min = bodyMinHeight)) {
                bodyContent()
                // Keep a full viewport of scrollable space after the final note block,
                // matching Keep's long blank area before the bottom actions.
                Spacer(modifier = Modifier.fillMaxWidth().height(bodyMinHeight / 10))
            }
        } else {
            BasicTextField(
                value = bodyState,
                readOnly = readOnly,
                onValueChange = {
                    if (readOnly) return@BasicTextField
                    bodyState = it
                    onContentUpdate(it)
                },
                textStyle = note.contentStyle.toCompose().copy(color = contentColor),
                modifier = Modifier
                    .fillMaxWidth()
            )
        }
    }
}

//Utilities
@Composable
fun NoteCardActionsTop(
    modifier: Modifier = Modifier,
    onBackClick: () -> Unit,
    onPinClick: () -> Unit,
    onSetNotificationClick: () -> Unit,
    reminderSet: Boolean = false,
    onSetArchived: () -> Unit,
    showActions: Boolean = true,
    isOwner: Boolean = true,
    isShared: Boolean = false,
    onShareClick: (() -> Unit)? = null
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        NoteCardActionIconButton(
            onClick = onBackClick,
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            description = "Back"
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onShareClick != null && (isOwner || isShared)) {
                NoteCardActionIconButton(
                    onClick = onShareClick,
                    icon = Icons.Filled.Group,
                    description = "Collaborators",
                    selected = isShared
                )
            }

            if (showActions && isOwner) {
                NoteCardActionIconButton(
                    onClick = onPinClick,
                    icon = Icons.Filled.Bookmark,
                    description = "Pin"
                )

                NoteCardActionIconButton(
                    onClick = onSetNotificationClick,
                    icon = Icons.Filled.NotificationAdd,
                    description = "Add reminder",
                    selected = reminderSet
                )

                NoteCardActionIconButton(
                    onClick = onSetArchived,
                    icon = Icons.Filled.Archive,
                    description = "Archive"
                )
            }
        }
    }
}

@Composable
fun NoteCardActionIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    FilledIconButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        colors = if (selected) {
            IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        } else {
            IconButtonDefaults.filledIconButtonColors()
        },
        modifier = modifier
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description
        )
    }
}

@Composable
fun NoteSyncIndicators(
    syncState: SyncState,
    isConflictCopy: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
    isShared: Boolean = false
) {
    val isPending = syncState != SyncState.SYNCED
    if (!isPending && !isConflictCopy && !isShared) return

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isShared) {
            Icon(
                imageVector = Icons.Outlined.Group,
                contentDescription = "Ghi chú chia sẻ",
                tint = contentColor.copy(alpha = 0.7f),
                modifier = Modifier.size(14.dp)
            )
        }
        if (isConflictCopy) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = "Bản sao xung đột",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Bản sao xung đột",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
        if (isPending) {
            Icon(
                imageVector = Icons.Outlined.CloudUpload,
                contentDescription = "Đang chờ đồng bộ",
                tint = contentColor.copy(alpha = 0.65f),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
