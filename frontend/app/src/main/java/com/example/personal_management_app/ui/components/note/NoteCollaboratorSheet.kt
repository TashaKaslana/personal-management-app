package com.example.personal_management_app.ui.components.note

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.personal_management_app.data.remote.CollaboratorDto

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteCollaboratorSheet(
    collaborators: List<CollaboratorDto>,
    isOwner: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    isOnline: Boolean,
    onDismiss: () -> Unit,
    onInvite: (emailOrUsername: String, role: String) -> Unit,
    onChangeRole: (userId: String, role: String) -> Unit,
    onRemove: (userId: String) -> Unit,
    onLeaveNote: (() -> Unit)? = null,
    ownerName: String? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var identifier by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf("EDITOR") }
    var showLeaveConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isOwner) "Chia sẻ ghi chú" else "Thành viên cộng tác",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            if (!isOnline) {
                Text(
                    text = "Cần kết nối mạng để quản lý cộng tác viên.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isOwner) {
                OutlinedTextField(
                    value = identifier,
                    onValueChange = { identifier = it },
                    label = { Text("Email hoặc tên đăng nhập") },
                    singleLine = true,
                    enabled = isOnline && !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedRole == "EDITOR",
                            onClick = { selectedRole = "EDITOR" },
                            label = { Text("Chỉnh sửa") },
                            enabled = isOnline && !isLoading
                        )
                        FilterChip(
                            selected = selectedRole == "VIEWER",
                            onClick = { selectedRole = "VIEWER" },
                            label = { Text("Chỉ xem") },
                            enabled = isOnline && !isLoading
                        )
                    }

                    Button(
                        onClick = {
                            if (identifier.isNotBlank()) {
                                onInvite(identifier.trim(), selectedRole)
                                identifier = ""
                            }
                        },
                        enabled = isOnline && !isLoading && identifier.isNotBlank()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mời")
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider()

            if (!ownerName.isNullOrBlank()) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(ownerName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Chủ sở hữu", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider()
            }

            if (isLoading && collaborators.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            } else if (collaborators.isEmpty()) {
                Text(
                    text = "Chưa có cộng tác viên nào.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(collaborators, key = { it.userId }) { member ->
                        val displayName = member.name?.takeIf { it.isNotBlank() }
                            ?: member.username?.takeIf { it.isNotBlank() }
                            ?: member.email
                            ?: member.userId
                        val subtitle = member.email ?: member.username.orEmpty()
                        val isEditor = member.role.equals("EDITOR", ignoreCase = true)
                        val isPending = member.status.equals("PENDING", ignoreCase = true)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isPending) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                        ) {
                                            Text(
                                                text = "Chờ xác nhận",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                if (subtitle.isNotBlank() && subtitle != displayName) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (isOwner) {
                                TextButton(
                                    onClick = {
                                        val nextRole = if (isEditor) "VIEWER" else "EDITOR"
                                        onChangeRole(member.userId, nextRole)
                                    },
                                    enabled = isOnline && !isLoading
                                ) {
                                    Text(if (isEditor) "Chỉnh sửa" else "Chỉ xem")
                                }
                                IconButton(
                                    onClick = { onRemove(member.userId) },
                                    enabled = isOnline && !isLoading
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = if (isPending) "Hủy lời mời" else "Xóa cộng tác viên",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else {
                                Text(
                                    text = if (isEditor) "Chỉnh sửa" else "Chỉ xem",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (!isOwner && onLeaveNote != null) {
                HorizontalDivider()
                OutlinedButton(
                    onClick = { showLeaveConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rời khỏi ghi chú", color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showLeaveConfirm && onLeaveNote != null) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("Rời khỏi ghi chú?") },
            text = { Text("Bạn sẽ không còn quyền truy cập ghi chú này cho đến khi chủ sở hữu mời lại.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveConfirm = false
                        onDismiss()
                        onLeaveNote()
                    }
                ) {
                    Text("Rời khỏi", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) {
                    Text("Hủy")
                }
            }
        )
    }
}
