package com.example.personal_management_app.ui.components.note

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.BorderOuter
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.example.personal_management_app.data.entities.TagEntity
import com.example.personal_management_app.utils.toComposeColor
import kotlin.math.roundToInt

/**
 * Grouped callbacks for panel-level actions wired from [NoteEditScreen] -> [NoteRenderer] -> [NotePanel].
 */
data class NotePanelActionCallbacks(
    val onSelectPanel: (String?) -> Unit = {},
    val onRequestRename: (NoteBlock.ModelBox) -> Unit = {},
    val onTogglePin: (String) -> Unit = {},
    val onRequestReminder: (NoteBlock.ModelBox) -> Unit = {},
    val onToggleShowProgress: (String) -> Unit = {},
    val onToggleShowBorder: (String) -> Unit = {},
    val onRequestTagPicker: (NoteBlock.ModelBox) -> Unit = {},
    val onDuplicatePanel: (String) -> Unit = {},
    val onCopyPanelText: (NoteBlock.ModelBox) -> Unit = {},
    val onRequestDeletePanel: (NoteBlock.ModelBox) -> Unit = {}
)

/**
 * Discord-style floating action bar anchored to the top-right edge of an active [NotePanel].
 * Uses a non-focusable [Popup] so it consumes zero layout space and never steals IME focus.
 */
@Composable
fun NotePanelFloatingActionBar(
    panel: NoteBlock.ModelBox,
    hasReminder: Boolean,
    canEditShared: Boolean,
    canEditPersonal: Boolean,
    callbacks: NotePanelActionCallbacks
) {
    var menuExpanded by remember(panel.id) { mutableStateOf(false) }
    val density = LocalDensity.current
    val offsetX = with(density) { (-6).dp.toPx().roundToInt() }
    val offsetY = with(density) { (-18).dp.toPx().roundToInt() }

    Popup(
        alignment = Alignment.TopEnd,
        offset = IntOffset(offsetX, offsetY),
        properties = PopupProperties(focusable = false)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
            tonalElevation = 4.dp,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                if (canEditShared) {
                    IconButton(
                        onClick = { callbacks.onRequestRename(panel) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Đổi tên bảng",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    IconButton(
                        onClick = { callbacks.onTogglePin(panel.id) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = if (panel.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (panel.pinned) "Bỏ ghim bảng" else "Ghim bảng",
                            tint = if (panel.pinned) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                if (canEditPersonal) {
                    IconButton(
                        onClick = { callbacks.onRequestReminder(panel) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = if (hasReminder) {
                                Icons.Filled.NotificationsActive
                            } else {
                                Icons.Outlined.NotificationAdd
                            },
                            contentDescription = "Lời nhắc bảng",
                            tint = if (hasReminder) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreHoriz,
                            contentDescription = "Tùy chọn bảng",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    NoteDropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        properties = PopupProperties(focusable = true)
                    ) {
                        if (canEditShared) {
                            DropdownMenuItem(
                                text = { Text("Hiện % checkbox") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailingIcon = if (panel.showProgress) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    menuExpanded = false
                                    callbacks.onToggleShowProgress(panel.id)
                                }
                            )

                            DropdownMenuItem(
                                text = { Text("Hiển thị viền") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.BorderOuter,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailingIcon = if (panel.showBorder) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    menuExpanded = false
                                    callbacks.onToggleShowBorder(panel.id)
                                }
                            )
                        }

                        if (canEditPersonal) {
                            DropdownMenuItem(
                                text = { Text("Gắn nhãn bảng") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Label,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    callbacks.onRequestTagPicker(panel)
                                }
                            )
                        }

                        if (canEditShared || canEditPersonal) {
                            NoteMenuSeparator()
                        }

                        if (canEditShared) {
                            DropdownMenuItem(
                                text = { Text("Nhân bản bảng") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    callbacks.onDuplicatePanel(panel.id)
                                }
                            )
                        }

                        DropdownMenuItem(
                            text = { Text("Sao chép nội dung") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.FileCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                callbacks.onCopyPanelText(panel)
                            }
                        )

                        if (canEditShared) {
                            NoteMenuSeparator()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Xóa bảng",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    callbacks.onRequestDeletePanel(panel)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact checkbox progress indicator displayed in the panel's top-left header when enabled.
 */
@Composable
fun PanelCheckboxProgressBadge(
    checked: Int,
    total: Int,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    val percent = if (total <= 0) 0 else (checked * 100) / total
    val fraction = if (total <= 0) 0f else (checked.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(contentColor.copy(alpha = 0.08f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = "$percent% ($checked/$total)",
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor.copy(alpha = 0.8f)
        )
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .width(34.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = contentColor.copy(alpha = 0.16f)
        )
    }
}

/**
 * Dialog to rename a panel; enforces a non-blank panel name.
 */
@Composable
fun RenamePanelDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> String?
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    var error by remember(initialName) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đổi tên bảng") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = if (it.trim().isBlank()) "Tên bảng không được để trống" else null
                    },
                    label = { Text("Tên bảng") },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let { msg ->
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.trim().isNotBlank(),
                onClick = {
                    val validationError = onConfirm(text)
                    if (validationError == null) {
                        onDismiss()
                    } else {
                        error = validationError
                    }
                }
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

/**
 * Multi-select picker for attaching the current user's personal tags to a specific panel.
 */
@Composable
fun PanelTagPickerDialog(
    panelName: String,
    allTags: List<TagEntity>,
    selectedTags: List<String>,
    onToggleTag: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nhãn cho \"$panelName\"") },
        text = {
            if (allTags.isEmpty()) {
                Text(
                    text = "Bạn chưa có nhãn nào. Hãy tạo nhãn ở mục Nhãn trước.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(allTags, key = { it.id }) { tag ->
                        val selected = tag.name in selectedTags
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onToggleTag(tag.name) }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(tag.color.toComposeColor())
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = tag.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Đã chọn",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Xong")
            }
        }
    )
}
