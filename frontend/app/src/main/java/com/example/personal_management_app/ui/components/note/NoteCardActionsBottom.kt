package com.example.personal_management_app.ui.components.note

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatClear
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import com.example.personal_management_app.data.media.NoteAudioRecorder
import com.example.personal_management_app.viewmodel.NoteEditViewModel
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun NoteCardActionsBottom(    viewModel: NoteEditViewModel? = null,
) {
    var showThemeDialog by remember { mutableStateOf(false) }
    var showStyleMenu by remember { mutableStateOf(false) }
    val focusedPanelId = viewModel?.focusedPanelId()

    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            NoteCardActionDropdown(
                icon = Icons.Filled.AddBox,
                iconDesc = "Add new content",
                dropdownMenu = { expanded, setExpanded ->
                    NoteCardAddingAction(
                        isExpanded = expanded,
                        setIsExpanded = setExpanded,
                        viewModel = viewModel
                    )
                }
            )

            NoteCardActionIconButton(
                icon = Icons.Filled.Palette,
                onClick = {
                    showThemeDialog = true
                },
                description = "Change theme"
            )

            //text style dialog
            Box {
                NoteCardActionIconButton(
                    icon = Icons.Filled.Style,
                    onClick = {
                        showStyleMenu = true
                    },
                    description = "Change style",
                    modifier = Modifier.focusProperties { canFocus = false }
                )
                NoteStyleMenu(
                    expanded = showStyleMenu,
                    onDismiss = { showStyleMenu = false },
                    heading = viewModel?.focusedHeading(),
                    bold = viewModel?.selectionHas(NoteInlineStyle.Bold) == true,
                    italic = viewModel?.selectionHas(NoteInlineStyle.Italic) == true,
                    underline = viewModel?.selectionHas(NoteInlineStyle.Underline) == true,
                    onHeading = { viewModel?.applyHeading(it) },
                    onInline = { viewModel?.toggleInlineStyle(it) },
                    onRemoveFormat = { viewModel?.removeFormat() }
                )
            }
        }

        NoteCardActionDropdown(
            icon = Icons.Filled.Menu,
            iconDesc = "Note menu",
            dropdownMenu = { expanded, setExpanded ->
                NoteCardMenuAction(
                    isExpanded = expanded,
                    setIsExpanded = setExpanded,
                    viewModel = viewModel
                )
            }
        )
    }

    if (showThemeDialog) {
        if (focusedPanelId != null) {
            NoteThemeDialog(
                selected = viewModel.panelBackground(focusedPanelId).orEmpty(),
                onSelect = { viewModel.updatePanelBackground(focusedPanelId, it) },
                onPickImage = { uri -> viewModel.updatePanelBackgroundImageFromUri(focusedPanelId, uri) },
                onInherit = { viewModel.updatePanelBackground(focusedPanelId, null) },
                onDismiss = { showThemeDialog = false }
            )
        } else {
            NoteThemeDialog(
                selected = viewModel?.note?.backgroundColor.orEmpty(),
                onSelect = {
                    viewModel?.updateBackground(it)
//                showThemeDialog = false // it should be preview state instead close immediately
                },
                onPickImage = { uri -> viewModel?.updateBackgroundImageFromUri(uri) },
                onDismiss = { showThemeDialog = false }
            )
        }
    }
}

@Composable
private fun NoteStyleMenu(
    expanded: Boolean,
    heading: NoteHeading?,
    bold: Boolean,
    italic: Boolean,
    underline: Boolean,
    onDismiss: () -> Unit,
    onHeading: (NoteHeading) -> Unit,
    onInline: (NoteInlineStyle) -> Unit,
    onRemoveFormat: () -> Unit
) {
    NoteDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false)
    ) {
        StyleMenuItem("H1", heading == NoteHeading.H1, leading = { HeadingBadge("H1") }) {
            onHeading(NoteHeading.H1)
        }
        StyleMenuItem("H2", heading == NoteHeading.H2, leading = { HeadingBadge("H2") }) {
            onHeading(NoteHeading.H2)
        }
        StyleMenuItem("Normal", heading == NoteHeading.Normal, leading = { HeadingBadge("¶") }) {
            onHeading(NoteHeading.Normal)
        }
        NoteMenuSeparator()
        StyleMenuItem("Bold", bold, leading = { Icon(Icons.Filled.FormatBold, contentDescription = null) }) {
            onInline(NoteInlineStyle.Bold)
        }
        StyleMenuItem("Italic", italic, leading = { Icon(Icons.Filled.FormatItalic, contentDescription = null) }) {
            onInline(NoteInlineStyle.Italic)
        }
        StyleMenuItem("Underline", underline, leading = { Icon(Icons.Filled.FormatUnderlined, contentDescription = null) }) {
            onInline(NoteInlineStyle.Underline)
        }
        NoteMenuSeparator()
        StyleMenuItem(
            "Remove format",
            false,
            leading = { Icon(Icons.Filled.FormatClear, contentDescription = null) },
            onClick = onRemoveFormat
        )
    }
}

@Composable
private fun StyleMenuItem(
    label: String,
    selected: Boolean,
    leading: @Composable () -> Unit,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                label,
                fontWeight = if (selected) FontWeight.SemiBold else null
            )
        },
        leadingIcon = leading,
        trailingIcon = if (selected) {
            {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        } else null,
        onClick = onClick,
        modifier = Modifier.focusProperties { canFocus = false }
    )
}

@Composable
private fun HeadingBadge(label: String) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun NoteCardActionDropdown(
    icon: ImageVector,
    iconDesc: String,
    dropdownMenu: @Composable (
        Boolean,
        (Boolean) -> Unit
    ) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }

    Box {
        FilledIconButton(
            onClick = { isExpanded = true },
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = iconDesc
            )
        }

        dropdownMenu(isExpanded) { isExpanded = it }
    }
}

@Composable
fun NoteCardAddingAction(
    isExpanded: Boolean,
    setIsExpanded: (Boolean) -> Unit,
    viewModel: NoteEditViewModel? = null,
) {
    val context = LocalContext.current
    var showAudioRecordDialog by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel?.addImageFromUri(uri)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showAudioRecordDialog = true
        }
    }

    NoteDropdownMenu(
        expanded = isExpanded,
        onDismissRequest = { setIsExpanded(false) }
    ) {
        NoteDropdownItem(
            label = "CheckBox",
            icon = Icons.Filled.CheckBox,
            onClick = {
                viewModel?.addCheckbox()
                setIsExpanded(false)
            }
        )
        NoteMenuSeparator()
        NoteDropdownItem(
            label = "Add Image",
            icon = Icons.Filled.Image,
            onClick = {
                setIsExpanded(false)
                imagePicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        )
        NoteMenuSeparator()
        NoteDropdownItem(
            label = "Record Audio",
            icon = Icons.Filled.Mic,
            onClick = {
                setIsExpanded(false)
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    showAudioRecordDialog = true
                } else {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        )
        NoteMenuSeparator()
        NoteDropdownItem(
            label = "Panel",
            icon = Icons.Filled.Dashboard,
            onClick = {
                viewModel?.addModelBox()
                setIsExpanded(false)
            }
        )
    }

    if (showAudioRecordDialog) {
        AudioRecordingDialog(
            onDismiss = { showAudioRecordDialog = false },
            onRecorded = { file, durationMs ->
                showAudioRecordDialog = false
                viewModel?.addRecordedAudio(file, durationMs)
            }
        )
    }
}

@Composable
private fun AudioRecordingDialog(
    onDismiss: () -> Unit,
    onRecorded: (File, Long) -> Unit
) {
    val context = LocalContext.current
    val recorder = remember { NoteAudioRecorder(context) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var started by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        started = recorder.start()
        onDispose {
            if (recorder.isRecording) {
                recorder.cancel()
            }
        }
    }

    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        val start = System.currentTimeMillis()
        while (recorder.isRecording) {
            elapsedMs = System.currentTimeMillis() - start
            delay(250L)
        }
    }

    AlertDialog(
        onDismissRequest = {
            recorder.cancel()
            onDismiss()
        },
        title = { Text("Ghi âm") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = null,
                    tint = Color.Red,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = if (started) formatAudioDuration(elapsedMs) else "Không thể khởi động micro",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = started,
                onClick = {
                    val result = recorder.stop()
                    if (result != null) {
                        onRecorded(result.file, result.durationMs)
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                recorder.cancel()
                onDismiss()
            }) {
                Text("Hủy")
            }
        }
    )
}

@Composable
fun NotePanelTypeDialog(
    selected: NotePanelType,
    onSelect: (NotePanelType) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Panel type") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                notePanelTypes.forEach { type ->
                    NotePanelTypeRow(
                        label = type.label,
                        selected = type == selected,
                        onClick = {
                            onSelect(type)
                            onDismiss()
                        }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun NotePanelTypeRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontWeight = if (selected) FontWeight.SemiBold else null
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}