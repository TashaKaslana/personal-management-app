package com.example.personal_management_app.ui.screen.note_screen

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.SubcomposeAsyncImage
import com.example.personal_management_app.data.media.MediaRef
import com.example.personal_management_app.data.realtime.LiveConnectionState
import com.example.personal_management_app.utils.isRemoteUrl
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.personal_management_app.dtos.toCompose
import com.example.personal_management_app.ui.components.tag.TagChip
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.NoteCardActionsBottom
import com.example.personal_management_app.ui.components.note.NoteCardActionsTop
import com.example.personal_management_app.ui.components.note.NoteCardTextEditor
import com.example.personal_management_app.ui.components.note.NoteCollaboratorSheet
import com.example.personal_management_app.ui.components.note.NotePanelActionCallbacks
import com.example.personal_management_app.ui.components.note.NoteRenderer
import com.example.personal_management_app.ui.components.note.NoteThemedSurface
import com.example.personal_management_app.ui.components.note.PanelTagPickerDialog
import com.example.personal_management_app.ui.components.note.RenamePanelDialog
import com.example.personal_management_app.ui.components.note.collaboratorCursorColor
import com.example.personal_management_app.ui.components.note.extractPlainText
import com.example.personal_management_app.ui.components.note.noteContentColor
import com.example.personal_management_app.ui.components.reminder.ReminderPickerDialog
import com.example.personal_management_app.ui.components.reminder.label
import com.example.personal_management_app.ui.components.utils.ShowToastMessage
import com.example.personal_management_app.viewmodel.NoteEditViewModel
import com.example.personal_management_app.viewmodel.NotificationViewModel
import com.example.personal_management_app.viewmodel.TagViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NoteEditScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    viewModel: NoteEditViewModel = hiltViewModel(),
    tagViewModel: TagViewModel = hiltViewModel()
) {
    val saveScope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val note = viewModel.note
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val liveConnectionState by viewModel.liveConnectionState.collectAsStateWithLifecycle()
    val activeCollaborators by viewModel.activeCollaborators.collectAsStateWithLifecycle()
    val panelUserMetaByPanelId by viewModel.panelUserMetaByPanelId.collectAsStateWithLifecycle()
    val liveAccessNotice = viewModel.liveAccessNotice
    val isArchivedOrDeleted = note?.archivedAt != null || note?.deletedAt != null
    val readOnly = isArchivedOrDeleted || note?.isViewer == true
    val canEditPersonalPanelMeta = !isArchivedOrDeleted
    val tags by tagViewModel.tags.collectAsStateWithLifecycle()
    val tagColors = remember(tags) { tags.associate { it.name to it.color } }
    var showReminderDialog by remember { mutableStateOf(false) }
    var showDeleteForeverDialog by remember { mutableStateOf(false) }
    var showCollaboratorSheet by remember { mutableStateOf(false) }
    var panelToRename by remember { mutableStateOf<NoteBlock.ModelBox?>(null) }
    var panelForReminder by remember { mutableStateOf<NoteBlock.ModelBox?>(null) }
    var panelForTags by remember { mutableStateOf<NoteBlock.ModelBox?>(null) }
    var panelToDelete by remember { mutableStateOf<NoteBlock.ModelBox?>(null) }

    val panelCallbacks = remember(viewModel, context) {
        NotePanelActionCallbacks(
            onSelectPanel = { panelId -> viewModel.selectPanel(panelId) },
            onRequestRename = { panel -> panelToRename = panel },
            onTogglePin = { panelId -> viewModel.togglePanelPinned(panelId) },
            onRequestReminder = { panel -> panelForReminder = panel },
            onToggleShowProgress = { panelId -> viewModel.togglePanelShowProgress(panelId) },
            onToggleShowBorder = { panelId -> viewModel.togglePanelShowBorder(panelId) },
            onRequestTagPicker = { panel -> panelForTags = panel },
            onDuplicatePanel = { panelId ->
                viewModel.duplicatePanel(panelId)
                Toast.makeText(context, "Đã nhân bản bảng", Toast.LENGTH_SHORT).show()
            },
            onCopyPanelText = { panel ->
                val text = panel.extractPlainText()
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText(panel.name, text))
                Toast.makeText(context, "Đã sao chép nội dung bảng", Toast.LENGTH_SHORT).show()
            },
            onRequestDeletePanel = { panel ->
                val hasMeta = panelUserMetaByPanelId[panel.id]?.reminder != null
                if (panel.blocks.isEmpty() && panel.title.isBlank() && !hasMeta) {
                    viewModel.deletePanel(panel.id)
                } else {
                    panelToDelete = panel
                }
            }
        )
    }

    LaunchedEffect(liveAccessNotice) {
        if (!liveAccessNotice.isNullOrBlank()) {
            Toast.makeText(context, liveAccessNotice, Toast.LENGTH_LONG).show()
            viewModel.consumeLiveAccessNotice()
            if (liveConnectionState == LiveConnectionState.REVOKED) {
                navController.popBackStack()
            }
        }
    }

    if (note == null) {
        ShowToastMessage(message = "Ghi chú không có sẵn, vui lòng thử lại")

        LaunchedEffect(Unit) {
            navController.navigate("note_screen")
        }
        return
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        val contentColor = noteContentColor(note.backgroundColor)
        NoteThemedSurface(
            background = note.backgroundColor,
            modifier = modifier
                .fillMaxSize()
                .padding(8.dp)
                .padding(innerPadding),
            shape = RoundedCornerShape(16.dp),
            expand = true
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
            ) {
                NoteCardActionsTop(
                    onBackClick = {
                        if (readOnly) {
                            if (!navController.popBackStack()) {
                                navController.navigate(
                                    if (note.deletedAt != null) "trash_screen" else "archive_screen"
                                )
                            }
                        } else if (!saving) {
                            saving = true
                            saveScope.launch {
                                try {
                                    viewModel.saveDraft()
                                    if (!isOnline) {
                                        Toast.makeText(
                                            context,
                                            "Đã lưu ngoại tuyến, sẽ tự đồng bộ khi có mạng",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    if (!navController.popBackStack()) navController.navigate("note_screen")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    onPinClick = {
                        viewModel.pin()
                    },
                    onSetNotificationClick = {
                        showReminderDialog = true
                    },
                    reminderSet = note.reminder != null,
                    onSetArchived = {
                        viewModel.setArchived()
                        navController.navigate("note_screen")
                    },
                    showActions = !readOnly,
                    isOwner = note.isOwner,
                    isShared = note.isShared,
                    onShareClick = if (note.deletedAt == null) {
                        {
                            viewModel.loadCollaborators()
                            showCollaboratorSheet = true
                        }
                    } else null
                )

                if (activeCollaborators.isNotEmpty() || (note.isShared && liveConnectionState == LiveConnectionState.OFFLINE)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        activeCollaborators.take(4).forEach { member ->
                            val initial = member.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
                            val cursorColor = collaboratorCursorColor(member.userId)
                            val avatarModel = member.avatarUrl
                                ?.trim()
                                ?.takeIf { MediaRef.isMediaRef(it) || isRemoteUrl(it) }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(cursorColor)
                                            .border(1.5.dp, cursorColor, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (avatarModel != null) {
                                            SubcomposeAsyncImage(
                                                model = avatarModel,
                                                contentDescription = member.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                                loading = {
                                                    Text(
                                                        text = initial,
                                                        color = Color.White,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                },
                                                error = {
                                                    Text(
                                                        text = initial,
                                                        color = Color.White,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            )
                                        } else {
                                            Text(
                                                text = initial,
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (member.isTyping) "${member.displayName} đang nhập..." else member.displayName,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        if (note.isShared && liveConnectionState == LiveConnectionState.OFFLINE) {
                            Text(
                                text = "Ngoại tuyến — lưu cục bộ",
                                fontSize = 11.sp,
                                color = contentColor.copy(alpha = 0.7f)
                            )
                        }
                    }
                }

                if (readOnly) {
                    if (note.deletedAt != null) {
                        val deletedTime = note.deletedAt
                        val dateFormatted = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(deletedTime))
                        val retentionMs = 30L * 24L * 60L * 60L * 1000L
                        val oneDayMs = 24L * 60L * 60L * 1000L
                        val diffMs = (deletedTime + retentionMs) - System.currentTimeMillis()
                        val daysLeft = if (diffMs <= 0L) 0 else ((diffMs + oneDayMs - 1) / oneDayMs).coerceIn(0L, 30L).toInt()
                        val remainingText = when {
                            daysLeft <= 0 -> "sắp bị xóa vĩnh viễn hôm nay"
                            daysLeft == 1 -> "còn 1 ngày nữa sẽ xóa"
                            else -> "còn $daysLeft ngày nữa sẽ xóa"
                        }
                        Text(
                            text = "Đã xóa: $dateFormatted • $remainingText",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (daysLeft <= 3) MaterialTheme.colorScheme.error else contentColor.copy(alpha = 0.8f)
                        )
                    } else if (note.archivedAt != null) {
                        Text(
                            text = "Đã lưu trữ",
                            style = MaterialTheme.typography.labelMedium,
                            color = contentColor
                        )
                    } else if (note.isViewer) {
                        Text(
                            text = "Chỉ xem — bạn không có quyền chỉnh sửa ghi chú này",
                            style = MaterialTheme.typography.labelMedium,
                            color = contentColor.copy(alpha = 0.8f)
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                note.reminder?.let { reminder ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.clickable(enabled = !readOnly && note.isOwner) {
                            showReminderDialog = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccessTime,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = reminder.label(),
                            color = contentColor,
                            fontSize = 12.sp
                        )
                    }
                }

                if (note.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        maxLines = 2
                    ) {
                        note.tags.forEach { name ->
                            TagChip(
                                name = name,
                                color = tagColors[name]
                            )
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                NoteCardTextEditor(
                    modifier = Modifier.fillMaxSize(),
                    bodyMinHeight = maxHeight,
                    note = note,
                    onTitleUpdate = { title, start, end ->
                        viewModel.updateTitle(title, start, end)
                    },
                    onBodyBlankClick = viewModel::focusNoteBody,
                    titleSpans = viewModel.titleSpans,
                    onContentUpdate = {
                        viewModel.updateContent(it)
                    },
                    contentColor = contentColor,
                    readOnly = readOnly,
                    caretOverride = viewModel.caretOverride,
                    onTitleCompositionChanged = viewModel::onFieldCompositionChanged,
                    activeCollaborators = activeCollaborators,
                    bodyContent = {
                        val audioPlaybackState by viewModel.audioPlaybackState.collectAsStateWithLifecycle()
                        NoteRenderer(
                            blocks = viewModel.blocks,
                            textStyle = note.contentStyle.toCompose().copy(color = contentColor),
                            parentBackground = note.backgroundColor,
                            onTextChange = viewModel::updateTextBlock,
                            bodyFocusRevision = viewModel.bodyFocusRevision,
                            onCheckboxChecked = viewModel::setCheckboxChecked,
                            onCheckboxLabelChange = viewModel::updateCheckboxLabel,
                            onModelTitleChange = viewModel::updateModelTitle,
                            pendingPanelFocusId = viewModel.pendingPanelFocusId,
                            focusedPanelId = viewModel.focusedPanelId(),
                            activePanelId = viewModel.activePanelId,
                            pendingScrollToPanelId = viewModel.pendingScrollToPanelId,
                            onPendingScrollConsumed = viewModel::consumePendingScrollToPanel,
                            panelUserMetaByPanelId = panelUserMetaByPanelId,
                            tagColors = tagColors,
                            canEditPersonalPanelMeta = canEditPersonalPanelMeta,
                            panelCallbacks = panelCallbacks,
                            onPanelFocusConsumed = viewModel::consumePanelFocus,
                            readOnly = readOnly,
                            caretOverride = viewModel.caretOverride,
                            onCompositionChanged = viewModel::onFieldCompositionChanged,
                            activeCollaborators = activeCollaborators,
                            audioPlaybackState = audioPlaybackState,
                            onToggleAudio = viewModel::toggleAudio,
                            onSeekAudio = viewModel::seekAudio
                        )
                    }
                )
                }

                if (showReminderDialog) {
                    ReminderPickerDialog(
                        initial = note.reminder,
                        onDismiss = { showReminderDialog = false },
                        onSave = {
                            viewModel.setReminder(it)
                            showReminderDialog = false
                        },
                        onClear = {
                            viewModel.clearReminder()
                            showReminderDialog = false
                        }
                    )
                }

                panelToRename?.let { targetPanel ->
                    RenamePanelDialog(
                        initialName = targetPanel.name,
                        onDismiss = { panelToRename = null },
                        onConfirm = { newName -> viewModel.renamePanel(targetPanel.id, newName) }
                    )
                }

                panelForReminder?.let { targetPanel ->
                    ReminderPickerDialog(
                        initial = panelUserMetaByPanelId[targetPanel.id]?.reminder,
                        onDismiss = { panelForReminder = null },
                        onSave = { reminder ->
                            viewModel.setPanelReminder(targetPanel.id, reminder)
                            panelForReminder = null
                            Toast.makeText(context, "Đã đặt lời nhắc cho bảng \"${targetPanel.name}\"", Toast.LENGTH_SHORT).show()
                        },
                        onClear = {
                            viewModel.clearPanelReminder(targetPanel.id)
                            panelForReminder = null
                            Toast.makeText(context, "Đã xóa lời nhắc của bảng", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                panelForTags?.let { targetPanel ->
                    val selectedPanelTags = panelUserMetaByPanelId[targetPanel.id]?.tags.orEmpty()
                    PanelTagPickerDialog(
                        panelName = targetPanel.name,
                        allTags = tags,
                        selectedTags = selectedPanelTags,
                        onToggleTag = { tagName -> viewModel.togglePanelTag(targetPanel.id, tagName) },
                        onCreateTag = { name ->
                            saveScope.launch {
                                val error = tagViewModel.save(null, name, com.example.personal_management_app.data.entities.tagColors.first())
                                if (error == null) viewModel.togglePanelTag(targetPanel.id, name)
                                else Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDismiss = { panelForTags = null }
                    )
                }

                panelToDelete?.let { targetPanel ->
                    AlertDialog(
                        onDismissRequest = { panelToDelete = null },
                        title = { Text("Xóa bảng \"${targetPanel.name}\"?") },
                        text = { Text("Toàn bộ nội dung bên trong bảng này sẽ bị xóa khỏi ghi chú.") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    viewModel.deletePanel(targetPanel.id)
                                    panelToDelete = null
                                }
                            ) {
                                Text("Xóa", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { panelToDelete = null }) {
                                Text("Hủy")
                            }
                        }
                    )
                }

                if (!readOnly) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    NoteCardActionsBottom(
                        viewModel = viewModel
                    )
                } else if (note.deletedAt != null) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.restore()
                                Toast.makeText(context, "Đã khôi phục ghi chú", Toast.LENGTH_SHORT).show()
                                navController.popBackStack()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestoreFromTrash,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Khôi phục")
                        }

                        Button(
                            onClick = { showDeleteForeverDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteForever,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Xóa vĩnh viễn")
                        }
                    }
                }
            }
        }
    }

    if (showCollaboratorSheet) {
        val notificationViewModel: NotificationViewModel = hiltViewModel()
        NoteCollaboratorSheet(
            collaborators = viewModel.collaborators,
            isOwner = note.isOwner,
            isLoading = viewModel.collaboratorsLoading,
            errorMessage = viewModel.collaboratorError,
            isOnline = isOnline,
            onDismiss = { showCollaboratorSheet = false },
            onInvite = { emailOrUsername, role ->
                viewModel.inviteCollaborator(emailOrUsername, role)
            },
            onChangeRole = { userId, role ->
                viewModel.updateCollaboratorRole(userId, role)
            },
            onRemove = { userId ->
                viewModel.removeCollaborator(userId)
            },
            onLeaveNote = if (!note.isOwner) {
                {
                    notificationViewModel.leaveSharedNote(note.id)
                    navController.popBackStack()
                }
            } else {
                null
            },
            ownerName = viewModel.ownerDisplayName ?: if (note.isOwner) "Bạn" else "Chủ sở hữu"
        )
    }

    if (showDeleteForeverDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteForeverDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(text = "Xóa vĩnh viễn ghi chú?")
            },
            text = {
                Text(text = "Ghi chú này sẽ bị xóa vĩnh viễn khỏi thiết bị và không thể khôi phục.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteForever()
                        showDeleteForeverDialog = false
                        Toast.makeText(context, "Đã xóa vĩnh viễn ghi chú", Toast.LENGTH_SHORT).show()
                        navController.popBackStack()
                    }
                ) {
                    Text("Xóa vĩnh viễn", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteForeverDialog = false }) {
                    Text("Hủy")
                }
            }
        )
    }
}
